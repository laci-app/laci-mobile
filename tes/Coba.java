package id.laci.hp;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/** Tries the protocol against a small copy of the laptop, only on this computer. With an address and a code: against the real one. */
public class Coba {
    static final String BASE = "/0123456789abcdef0123456789abcdef/", KEY = "fedcba9876543210fedcba9876543210";
    static final AtomicLong received = new AtomicLong();
    static volatile String lastPath, lastBody;
    static volatile String print;
    static volatile boolean liar;
    static String theirs, nonce;
    static int pages, round;

    public static void main(String[] args) throws Exception {
        try {
            if (args.length == 2) real(args[0], args[1]);
            else fake(args[0]);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
        System.out.println("Semua cocok");
        // Threads of the server may still wait, and the build with them.
        System.exit(0);
    }

    static void fake(String store) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = new java.io.FileInputStream(store)) { keys.load(in, "laci-tes".toCharArray()); }
        KeyManagerFactory own = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        own.init(keys, "laci-tes".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(own.getKeyManagers(), null, null);
        StringBuilder hex = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(keys.getCertificate("tes").getEncoded())) hex.append(String.format("%02x", b));
        print = hex.toString();
        HttpsServer server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.setExecutor(Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; }));
        server.createContext("/", Coba::serve);
        server.start();
        String at = "127.0.0.1:" + server.getAddress().getPort();

        same(Laptop.address(" http://192.168.1.5:8765/ "), "192.168.1.5:8765");
        same(Laptop.address("10,0,0,7"), "10.0.0.7:8765");
        for (String bad : new String[] {"8.8.8.8", "172.32.0.1", "192.168.1", "192.168.1.256", "192.168.1.5:0", "192.168.1.5:99999", "laptop", "192.168.1.5@8.8.8.8", ""}) same(Laptop.address(bad), null);
        same(Laptop.neighbours(Arrays.asList("192.168.1.5", "192.168.1.9")).size(), 252);
        same(Laptop.neighbours(Collections.singletonList("8.8.8.8")).size(), 0);

        same(Laptop.hello(at, 2000), "LAPTOP-TES");
        // An older or newer laptop is still found, and then says which side to update.
        String ours = greeting;
        greeting = "laci " + (Laptop.VERSION + 1) + "\nLAPTOP-TES";
        same(Laptop.hello(at, 2000), "LAPTOP-TES");
        refused(0, "di HP", () -> Laptop.enter(at, "123456", "HP"));
        refused(0, "di HP", () -> Laptop.back(at, KEY, print));
        greeting = "laci " + (Laptop.VERSION - 1) + "\nLAPTOP-TES";
        refused(0, "di laptop", () -> Laptop.enter(at, "123456", "HP"));
        greeting = "<html>";
        same(Laptop.hello(at, 2000), null);
        greeting = ours;
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            long start = System.nanoTime();
            same(Laptop.hello("127.0.0.1:" + silent.getLocalPort(), 300), null);
            check(System.nanoTime() - start < 2_000_000_000L, "a silent address must not hold us up");
        }

        same(Laptop.seal("ab", "hp", 0, '1', "cd"), "c24016106801935c0f86040432a879bce8ba78ce8272207871770ff2bc91e38c");
        refused(0, "6 angka", () -> Laptop.enter(at, "12345", "HP"));
        refused(403, "salah", () -> Laptop.enter(at, "123450", "HP"));
        refused(0, "terpakai", () -> Laptop.enter(at, "123450", "HP"));
        // Somebody in between: does not know the code, or has another certificate than the laptop.
        liar = true;
        refused(0, "tidak aman", () -> Laptop.enter(at, "555555", "HP"));
        liar = false;
        String real = print;
        print = "0".repeat(64);
        refused(403, "salah", () -> Laptop.enter(at, "444444", "HP"));
        print = real;
        String[] in = Laptop.enter(at, "123456", "HP\nku");
        same(in[0], BASE);
        same(in[1], KEY);
        same(in[2], print);
        refused(403, "Buka", () -> Laptop.back(at, "0".repeat(32), print));
        try {
            Laptop.back(at, KEY, "0".repeat(64));
            check(false, "the key must not go to another laptop");
        } catch (IOException e) {
            check(!(e instanceof Laptop.Refused), "" + e);
        }

        Laptop laptop = Laptop.back(at, in[1], in[2]);
        check(laptop.contents().contains("Laporan & é.txt"), "list");
        laptop.text("halo é");
        refused(0, "terlalu panjang", () -> laptop.text(new String(new char[Laptop.LONGEST_TEXT + 1]).replace('\0', 'a')));
        laptop.file("foto 100% & é+.jpg", new ByteArrayInputStream(new byte[70000]), 70000, d -> { });
        same(lastPath, "kirim?nama=foto%20100%25%20%26%20%C3%A9%2B.jpg");
        same(received.get(), 70000L);
        laptop.file("kosong.txt", new ByteArrayInputStream(new byte[0]), 0, d -> { });
        refused(0, "dibaca", () -> laptop.file("pendek", new ByteArrayInputStream(new byte[10]), 99999, d -> { }));

        // More than the memory of this test (-Xmx48m), so it can only pass when it is streamed.
        long large = 400L << 20;
        long[] seen = {0};
        laptop.file("besar.bin", zeros(large), large, d -> seen[0] = d);
        same(received.get(), large);
        same(seen[0], large);
        try {
            laptop.file("batal.bin", zeros(large), large, d -> { if (d > 5 << 20) throw new IOException("batal"); });
            check(false, "must stop");
        } catch (IOException e) {
            same(e.getMessage(), "batal");
        }
        Thread stopper = new Thread(() -> { try { Thread.sleep(300); } catch (InterruptedException e) { } laptop.stop(); });
        stopper.start();
        try {
            laptop.file("macet", zeros(large), large, d -> { });
            check(false, "must stop");
        } catch (IOException e) {
            check(Laptop.reason(e).startsWith("Laptop tidak menjawab"), "" + e);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        laptop.fetch(0, "Laporan & é.txt", out, d -> { });
        same(out.size(), 200000);
        refused(0, "berubah", () -> laptop.fetch(0, "lain.txt", out, d -> { }));
        refused(404, "tidak ada lagi", () -> laptop.fetch(9, "x", out, d -> { }));
        check(laptop.list("Documents/Surat é", "").contains("daftar"), "folder");
        same(lastBody, KEY + "\nDocuments/Surat é\n");
        // The first screen, from a laptop that says what was opened lately and from an older one.
        same(laptop.list("", ""), first);
        same(lastBody, KEY + "\n\n");
        first = "{\"items\":[],\"more\":false}";
        same(laptop.list("", ""), first);
        same(Laptop.steps(""), Arrays.asList(""));
        same(Laptop.steps("D:"), Arrays.asList("", "D:"));
        same(Laptop.steps("D:/Surat é/2026"), Arrays.asList("", "D:", "D:/Surat é", "D:/Surat é/2026"));
        same(Laptop.within("D:/Surat", "D:/Surat") && Laptop.within("D:/Surat/2026", "D:/Surat"), true);
        same(Laptop.within("D:/Surat lama", "D:/Surat") || Laptop.within("D:", "D:/Surat") || Laptop.within("", "D:/Surat"), false);
        same(Laptop.last("D:/Surat é") + Laptop.last("D:") + Laptop.last(""), "Surat éD:");
        laptop.list("", "undangan rapat");
        same(lastBody, KEY + "\n\nundangan rapat");
        ByteArrayOutputStream looked = new ByteArrayOutputStream();
        laptop.fetch("Documents/Laporan & é.txt", "Laporan & é.txt", looked, d -> { });
        same(looked.size(), 200000);
        refused(403, "belum boleh", () -> new Laptop(at, new Laptop.Door(print), BASE).list("", ""));

        OutputStream full = new OutputStream() { public void write(int b) throws IOException { throw new IOException("full"); } };
        refused(0, "penyimpanan", () -> laptop.fetch(0, "Laporan & é.txt", full, d -> { }));

        refused(400, "Belum ada", laptop::pdf);
        same(laptop.page(new ByteArrayInputStream(new byte[5000]), 5000, new float[] {0, .08f, 1.2f, 0, 1, 1, -1, .92f}), 1);
        same(lastPath, "pindai?sudut=0.0,0.08,1.0,0.0,1.0,1.0,0.0,0.92");
        same(laptop.pdf(), "Pindaian.pdf");
        refused(404, "Tidak ada", () -> new Laptop(at, new Laptop.Door(print), "/salah/").contents());

        server.stop(0);
        try {
            laptop.contents();
            check(false, "must be gone");
        } catch (IOException e) {
            check(Laptop.reason(e).startsWith("Laptop tidak menjawab"), "" + e);
        }
    }

    static volatile String first = "{\"items\":[],\"more\":false,\"recent\":[{\"name\":\"Surat é.txt\",\"path\":\"Documents/Surat é.txt\",\"about\":\"3 B, 25 Des 09.30\",\"folder\":false}],\"pins\":[]}";
    static volatile String greeting = "laci " + Laptop.VERSION + "\nLAPTOP-TES";

    static void serve(HttpExchange x) throws IOException {
        // As the laptop does. This server hangs up without saying so, and the next question then went to a closed line.
        x.getResponseHeaders().set("Connection", "close");
        String path = x.getRequestURI().toString();
        if (path.equals("/halo")) { reply(x, 200, greeting); return; }
        if (path.equals("/masuk")) {
            String[] lines = new String(x.getRequestBody().readAllBytes(), "UTF-8").split("\n", -1);
            if (lines[0].equals(KEY)) reply(x, 200, BASE);
            else reply(x, 403, "Buka \"Kirim lewat HP\" di laptop dulu, lalu coba lagi.");
            return;
        }
        if (path.equals("/kenal")) {
            String[] lines = new String(x.getRequestBody().readAllBytes(), "UTF-8").split("\n", -1);
            String code = "123456", opens = nonce;
            if (lines[0].isEmpty()) { round = 0; opens = ""; }
            else if (!liar && !Laptop.seal(lines[1], "hp", round, code.charAt(round), print).equals(theirs)) { reply(x, 403, "Kodenya salah."); return; }
            else round++;
            if (round == 6) { reply(x, 200, "id\n" + opens + "\n" + (lines[2].equals("HP ku") ? BASE : "?") + "\n" + KEY); return; }
            theirs = lines[2];
            nonce = "n" + System.nanoTime();
            reply(x, 200, "id\n" + opens + "\n" + Laptop.seal(nonce, "laptop", round, code.charAt(round), print));
            return;
        }
        if (!path.startsWith(BASE)) { reply(x, 404, "Tidak ada"); return; }
        path = lastPath = path.substring(BASE.length());
        if (path.equals("isi")) reply(x, 200, "{\"files\":[{\"name\":\"Laporan & é.txt\",\"size\":\"195 KB\"}],\"text\":\"\"}");
        else if (path.equals("lihat")) {
            lastBody = new String(x.getRequestBody().readAllBytes(), "UTF-8");
            if (lastBody.startsWith(KEY + "\n")) reply(x, 200, lastBody.equals(KEY + "\n\n") ? first : "{\"daftar\":1}"); else reply(x, 403, "HP ini belum boleh melihat file.");
        } else if (path.startsWith("ambil/0?nama=") || path.equals("lihat-ambil")) {
            // Without a length: another version may do that.
            x.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"Laporan _ _.txt\"; filename*=UTF-8''Laporan%20%26%20%C3%A9.txt");
            x.sendResponseHeaders(200, 0);
            try (OutputStream out = x.getResponseBody()) { out.write(new byte[200000]); }
        } else if (path.startsWith("ambil/")) reply(x, 404, "File ini tidak ada lagi di laptop");
        else {
            if (path.endsWith("macet")) { try { Thread.sleep(20000); } catch (InterruptedException e) { } }
            if (path.startsWith("kirim") && x.getRequestHeaders().getFirst("Content-Length") == null) { reply(x, 400, "Ukuran file tidak diketahui"); return; }
            long n = 0;
            byte[] buffer = new byte[65536];
            for (int k; (k = x.getRequestBody().read(buffer)) >= 0; ) n += k;
            received.set(n);
            if (path.startsWith("pindai")) reply(x, 200, "" + ++pages);
            else if (path.equals("jadi-pdf")) { reply(x, pages > 0 ? 200 : 400, pages > 0 ? "Pindaian.pdf" : "Belum ada halaman"); pages = 0; }
            else reply(x, 200, "Sampai");
        }
    }

    static void reply(HttpExchange x, int status, String text) throws IOException {
        byte[] bytes = text.getBytes("UTF-8");
        x.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = x.getResponseBody()) { out.write(bytes); }
    }

    /** serve_for_a_phone in src/phone.rs prints the address and the code. LACI_HP holds only Daftar.txt with "isi". */
    static void real(String at, String code) throws Exception {
        System.out.println("laptop: " + Laptop.hello(at, 2000));
        String[] in = Laptop.enter(at, code, "HP tes");
        Laptop laptop = Laptop.back(at, in[1], in[2]);
        System.out.println(laptop.contents());
        laptop.text("halo é dari tes");
        laptop.file("tes 100% & é+.bin", zeros(50 << 20), 50 << 20, d -> { });
        refused(400, "Belum ada", laptop::pdf);
        refused(404, "tidak ada lagi", () -> laptop.fetch(999, "x", new ByteArrayOutputStream(), d -> { }));
        refused(404, "tidak ada lagi", () -> laptop.fetch(0, "lain.txt", new ByteArrayOutputStream(), d -> { }));
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        laptop.fetch(0, "Daftar.txt", list, d -> { });
        same(list.toString("UTF-8"), "isi");
        Laptop looks = Laptop.back(at, "0123456789abcdef0123456789abcdef", in[2]);
        System.out.println(looks.list("", "") + looks.list("Documents", "") + looks.list("", "txt"));
        refused(403, "belum boleh", () -> laptop.list("", ""));
        refused(404, "tidak boleh", () -> looks.list("Documents/..", ""));
        refused(404, "tidak boleh", () -> looks.fetch("Documents/../../Daftar.txt", "Daftar.txt", new ByteArrayOutputStream(), d -> { }));
        laptop.fresh();
        java.awt.image.BufferedImage paper = new java.awt.image.BufferedImage(600, 800, java.awt.image.BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(paper, "jpg", jpeg);
        same(laptop.page(new ByteArrayInputStream(jpeg.toByteArray()), jpeg.size(), new float[] {.1f, .1f, .9f, .1f, .9f, .9f, .1f, .9f}), 1);
        System.out.println("pdf: " + laptop.pdf());
    }

    static InputStream zeros(long size) {
        return new InputStream() {
            long left = size;
            public int read() { return left-- > 0 ? 0 : -1; }
            public int read(byte[] b, int at, int n) {
                if (left <= 0) return -1;
                int k = (int) Math.min(n, left);
                left -= k;
                return k;
            }
        };
    }

    interface Act { void run() throws Exception; }

    static void refused(int status, String part, Act act) throws Exception {
        try {
            act.run();
        } catch (Laptop.Refused e) {
            check(e.status == status && e.getMessage().contains(part), e.status + " " + e.getMessage());
            return;
        }
        check(false, "not refused: " + part);
    }

    static void same(Object got, Object wanted) {
        check(got == null ? wanted == null : got.toString().equals("" + wanted), got + " instead of " + wanted);
    }

    static void check(boolean good, String message) {
        if (!good) throw new AssertionError(message);
    }
}
