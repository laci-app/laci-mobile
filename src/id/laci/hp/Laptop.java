package id.laci.hp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Proxy;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Talks to Laci on the laptop (laci-desktop/src/phone.rs), always encrypted. Nothing of Android in here, so tes/Coba.java can try it. */
final class Laptop {
    static final int PORT = 8765;
    /** The same as in laptop.rs of laci-desktop. Goes up when an older Laci would no longer understand what is said. */
    static final int VERSION = 1;
    private static final Pattern GREETING = Pattern.compile("laci (\\d{1,6})\n([^\n]*)\\s*");
    static final int LONGEST_TEXT = 1 << 20;
    private static final String GONE = "Laptop tidak menjawab. Cek Laci di laptop masih terbuka dan Wi-Fi-nya sama.";
    private static final Pattern IP = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?::(\\d{1,5}))?");

    /** Has a sentence for the user. Status 0 when it did not come from the laptop. */
    static final class Refused extends IOException {
        final int status;

        Refused(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /**
     * The certificate of a laptop is its own, signed by nobody. So what counts is its print (SHA-256): the code
     * proves it the first time (`enter`), and from then on only the laptop with that print gets the key.
     */
    static final class Door implements X509TrustManager {
        private volatile String print;
        private final boolean any;
        final SSLSocketFactory sockets;

        /** Without a print: only for the first laptop that is met. */
        Door(String print) { this(print, false); }

        private Door(String print, boolean any) {
            this.print = print;
            this.any = any;
            try {
                SSLContext context = SSLContext.getInstance("TLS");
                context.init(null, new TrustManager[] {this}, null);
                sockets = context.getSocketFactory();
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
            if (any) return;
            String seen = hex(digest(chain[0].getEncoded()));
            synchronized (this) {
                if (print == null) print = seen;
            }
            if (!print.equals(seen)) throw new CertificateException("another laptop");
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException { throw new CertificateException(); }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }

    /** Only to ask who is there. Nothing that this door brings is trusted, and nothing secret goes through it. */
    private static final Door ANYONE = new Door(null, true);
    private static final SecureRandom RANDOM = new SecureRandom();

    interface Progress {
        /** Throws to stop. */
        void at(long done) throws IOException;
    }

    interface Found {
        void laptop(String address, String name);
    }

    final String address;
    private final Door door;
    private final String base;
    /** Of this phone; only `back` knows it. */
    private String key = "";
    private volatile HttpsURLConnection busy;

    Laptop(String address, Door door, String base) {
        this.address = address;
        this.door = door;
        this.base = base;
    }

    /** What to tell the user. */
    static String reason(Exception e) {
        return e instanceof Refused ? e.getMessage() : GONE;
    }

    /** The name of the laptop, or null when nothing of ours answers there. */
    static String hello(String address, int wait) {
        try {
            Matcher greeting = GREETING.matcher(answer(open(address, ANYONE, "/halo", wait), 500));
            if (!greeting.matches()) return null;
            String name = greeting.group(2).trim();
            return name.isEmpty() ? "Laptop" : name;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Before anything else is said. A laptop with another version would only give strange answers. */
    private static void check(String address, Door door) throws IOException {
        Matcher greeting = GREETING.matcher(answer(open(address, door, "/halo", 4000), 500));
        if (!greeting.matches()) throw strange();
        int theirs = Integer.parseInt(greeting.group(1));
        if (theirs < VERSION) throw new Refused(0, "Laci di laptop masih versi lama. Update dulu di laptop.");
        if (theirs > VERSION) throw new Refused(0, "Laci di HP ini masih versi lama. Update dulu di HP.");
    }

    /** Asks all neighbours of these own addresses at once. Takes about three seconds. */
    static void search(List<String> own, Found found) {
        List<Callable<Void>> all = new ArrayList<>();
        for (String neighbour : neighbours(own)) {
            all.add(() -> {
                // Shorter would miss a phone or laptop that has just woken up: a lost first packet is repeated after a second.
                String name = hello(neighbour, 1500);
                if (name != null) found.laptop(neighbour, name);
                return null;
            });
        }
        ExecutorService pool = Executors.newFixedThreadPool(128);
        try {
            pool.invokeAll(all);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
    }

    // ponytail: only the own /24 and the usual port; for anything else the address can be typed.
    static List<String> neighbours(List<String> own) {
        List<String> out = new ArrayList<>();
        for (String ip : own) {
            if (address(ip) == null) continue;
            String start = ip.substring(0, ip.lastIndexOf('.') + 1);
            for (int i = 1; i < 255; i++) {
                String other = start + i + ":" + PORT;
                if (!own.contains(start + i) && !out.contains(other)) out.add(other);
            }
        }
        return out;
    }

    /** "192.168.1.5:8765" from what somebody typed, or null. Only private addresses: a code must never go to the internet. */
    static String address(String typed) {
        String text = typed.trim().replace(',', '.').replaceFirst("^(?i)https?://", "").replaceFirst("/.*$", "");
        Matcher m = IP.matcher(text);
        if (!m.matches()) return null;
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(m.group(i + 1));
            if (n[i] > 255) return null;
        }
        int port = m.group(5) == null ? PORT : Integer.parseInt(m.group(5));
        boolean near = n[0] == 10 || n[0] == 127 || n[0] == 192 && n[1] == 168 || n[0] == 169 && n[1] == 254
                || n[0] == 172 && n[1] >= 16 && n[1] < 32;
        return near && port > 0 && port < 65536 ? n[0] + "." + n[1] + "." + n[2] + "." + n[3] + ":" + port : null;
    }

    /** The code of the last meeting that got as far as opening an envelope. */
    private static String spent = "";

    /**
     * With the code of six numbers and the name of this phone. Gives the base, the key to come back with and the print
     * of the laptop. Both sides prove the code number by number, bound to the print that they see (secure.rs), so
     * somebody in between can only guess once.
     */
    static String[] enter(String address, String code, String device) throws IOException {
        if (!code.matches("[0-9]{6}")) throw new Refused(0, "Kodenya 6 angka.");
        // Somebody in between may have learned a part of it.
        if (code.equals(spent)) throw new Refused(0, "Kode ini sudah terpakai. Tutup dan buka lagi jendelanya di laptop, lalu ketik kode yang baru.");
        Door door = new Door(null);
        check(address, door);
        String print = door.print, id = "", opens = "", theirs = "";
        for (int round = 0; round <= 6; round++) {
            byte[] random = new byte[32];
            RANDOM.nextBytes(random);
            String mine = hex(random);
            String next = round < 6 ? seal(mine, "hp", round, code.charAt(round), print) : device.replaceAll("\\p{Cntrl}", " ");
            if (round > 0) spent = code;
            String[] lines = ask(address, door, "/kenal", id + "\n" + opens + "\n" + next).split("\n", -1);
            if (lines.length != (round < 6 ? 3 : 4)) throw strange();
            if (round > 0 && !seal(lines[1], "laptop", round - 1, code.charAt(round - 1), print).equals(theirs)) {
                throw new Refused(0, "Sambungan ini tidak aman, jadi dihentikan. Coba lagi dengan kode baru.");
            }
            if (round == 6) {
                if (!lines[3].matches("[0-9a-f]{32}")) throw strange();
                return new String[] {base(lines[2]), lines[3], print};
            }
            id = lines[0];
            opens = mine;
            theirs = lines[2];
        }
        throw strange();
    }

    /** The same as `seal` in secure.rs. */
    static String seal(String nonce, String side, int round, char digit, String print) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(nonce.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return hex(mac.doFinal(("laci " + side + " " + round + " " + digit + " " + print).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // An empty nonce, from something that is not Laci.
            return "";
        }
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        return out.toString();
    }

    /** With the remembered key, which only the laptop with this print gets. */
    static Laptop back(String address, String key, String print) throws IOException {
        Door door = new Door(print);
        check(address, door);
        Laptop laptop = new Laptop(address, door, base(ask(address, door, "/masuk", key)));
        laptop.key = key;
        return laptop;
    }

    private static String ask(String address, Door door, String path, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return answer(post(open(address, door, path, 10000), new ByteArrayInputStream(bytes), bytes.length, done -> { }), 500);
    }

    private static String base(String text) throws IOException {
        if (!text.trim().matches("/[0-9a-f]{32}/")) throw strange();
        return text.trim();
    }

    private static IOException strange() {
        return new Refused(0, "Laci di laptop tidak cocok dengan versi di HP ini. Coba update dua-duanya.");
    }

    /** What the laptop offers, as JSON. */
    String contents() throws IOException {
        return answer(open(address, door, base + "isi", 6000), 16 << 20);
    }

    /** What is in a folder of the laptop, or below it with the words of `query` in the name. As JSON. */
    String list(String path, String query) throws IOException {
        return answer(look("lihat", path, query), 16 << 20);
    }

    /** The folders on the way to `path`, from the start: "", "D:", "D:/Kantor", "D:/Kantor/2026". */
    static List<String> steps(String path) {
        List<String> steps = new ArrayList<>();
        steps.add("");
        for (int i = path.indexOf('/'); i >= 0; i = path.indexOf('/', i + 1)) steps.add(path.substring(0, i));
        if (!path.isEmpty()) steps.add(path);
        return steps;
    }

    /** Whether `path` is this folder or something in it. */
    static boolean within(String path, String folder) {
        return path.equals(folder) || path.startsWith(folder + "/");
    }

    /** "Kantor" of "D:/Kantor", and "D:" of "D:". */
    static String last(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** The key goes along each time, because only some phones may look. */
    private HttpsURLConnection look(String what, String path, String query) throws IOException {
        byte[] bytes = (key + "\n" + path + "\n" + query).getBytes(StandardCharsets.UTF_8);
        return post(open(address, door, base + what, 30000), new ByteArrayInputStream(bytes), bytes.length, done -> { });
    }

    void text(String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LONGEST_TEXT) throw new Refused(0, "Teksnya terlalu panjang. Kirim sebagai file saja.");
        send("teks", new ByteArrayInputStream(bytes), bytes.length, done -> { });
    }

    /** Exactly `size` bytes: the laptop refuses a file without a size. */
    void file(String name, InputStream in, long size, Progress progress) throws IOException {
        send("kirim?nama=" + encode(name), in, size, progress);
    }

    /** An upright JPEG and the corners of the paper as parts of it. Gives the number of pages so far. */
    int page(InputStream photo, long size, float[] corners) throws IOException {
        StringBuilder numbers = new StringBuilder();
        for (float corner : corners) {
            // Not String.format: many languages write a comma.
            numbers.append(numbers.length() > 0 ? "," : "").append(Math.round(Math.max(0, Math.min(1, corner)) * 10000) / 10000f);
        }
        try {
            return Integer.parseInt(send("pindai?sudut=" + numbers, photo, size, done -> { }).trim());
        } catch (NumberFormatException e) {
            throw strange();
        }
    }

    /** Forgets the pages of a document that was never finished. */
    void fresh() throws IOException {
        send("pindai-baru", new ByteArrayInputStream(new byte[0]), 0, done -> { });
    }

    /** Makes the PDF of all pages and gives its name. */
    String pdf() throws IOException {
        return send("jadi-pdf", new ByteArrayInputStream(new byte[0]), 0, done -> { });
    }

    private String send(String path, InputStream in, long size, Progress progress) throws IOException {
        // Long: the laptop straightens a page, or a slow disk still has to write the end of a large file.
        busy = open(address, door, base + path, 120000);
        try {
            return answer(post(busy, in, size, progress), 500);
        } finally {
            busy = null;
        }
    }

    /** The laptop knows its files by number only, and the list may have changed, so the name is checked. */
    void fetch(int index, String name, OutputStream out, Progress progress) throws IOException {
        save(open(address, door, base + "ambil/" + index + "?nama=" + encode(name), 30000), name, out, progress);
    }

    /** A file from `list`. */
    void fetch(String path, String name, OutputStream out, Progress progress) throws IOException {
        save(look("lihat-ambil", path, ""), name, out, progress);
    }

    private void save(HttpsURLConnection c, String name, OutputStream out, Progress progress) throws IOException {
        busy = c;
        try {
            if (c.getResponseCode() != 200) answer(c, 500);
            if (!name.equals(nameIn(c.getHeaderField("Content-Disposition")))) {
                throw new Refused(0, "Daftar di laptop baru berubah. Pilih lagi filenya.");
            }
            long size = c.getContentLengthLong(), done = 0;
            byte[] buffer = new byte[128 << 10];
            try (InputStream in = c.getInputStream()) {
                for (int n; (n = in.read(buffer)) >= 0; ) {
                    try {
                        out.write(buffer, 0, n);
                    } catch (IOException e) {
                        throw new Refused(0, "Tidak bisa disimpan. Cek penyimpanan HP masih cukup.");
                    }
                    progress.at(done += n);
                }
            }
            if (size >= 0 && done != size) throw new IOException("cut off");
        } finally {
            busy = null;
            c.disconnect();
        }
    }

    /** Ends what is on its way. Not for the main thread. */
    void stop() {
        HttpsURLConnection c = busy;
        if (c != null) c.disconnect();
    }

    static String encode(String name) {
        try {
            return URLEncoder.encode(name, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    static String nameIn(String disposition) {
        String mark = "filename*=UTF-8''";
        int at = disposition == null ? -1 : disposition.indexOf(mark);
        try {
            return at < 0 ? null : URLDecoder.decode(disposition.substring(at + mark.length()), "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
    }

    private static HttpsURLConnection open(String address, Door door, String path, int wait) throws IOException {
        // An office network may have a proxy, and that cannot reach the laptop.
        HttpsURLConnection c = (HttpsURLConnection) new URL("https://" + address + path).openConnection(Proxy.NO_PROXY);
        c.setSSLSocketFactory(door.sockets);
        // The print says who it is; the address changes.
        c.setHostnameVerifier((host, session) -> true);
        c.setConnectTimeout(Math.min(wait, 4000));
        c.setReadTimeout(wait);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("Connection", "close");
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }

    private static HttpsURLConnection post(HttpsURLConnection c, InputStream in, long size, Progress progress) throws IOException {
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(size);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        progress.at(0);
        try {
            OutputStream out = c.getOutputStream();
            byte[] buffer = new byte[128 << 10];
            for (long done = 0; done < size; ) {
                int n;
                try {
                    n = in.read(buffer, 0, (int) Math.min(buffer.length, size - done));
                } catch (IOException | RuntimeException e) {
                    n = -1;
                }
                if (n < 0) throw new Refused(0, "File ini gagal dibaca.");
                out.write(buffer, 0, n);
                progress.at(done += n);
            }
            out.close();
            return c;
        } catch (IOException | RuntimeException e) {
            // Without this the laptop would wait for the rest.
            c.disconnect();
            throw e;
        }
    }

    private static String answer(HttpsURLConnection c, int limit) throws IOException {
        try {
            int status = c.getResponseCode();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = status == 200 ? c.getInputStream() : c.getErrorStream()) {
                byte[] buffer = new byte[8192];
                for (int n; in != null && (n = in.read(buffer)) >= 0; ) {
                    if (bytes.size() + n > limit) throw strange();
                    bytes.write(buffer, 0, n);
                }
            }
            String text = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            if (status != 200) throw new Refused(status, text.trim().isEmpty() ? "Gagal, coba lagi" : text.trim());
            return text;
        } finally {
            c.disconnect();
        }
    }
}
