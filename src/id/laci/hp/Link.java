package id.laci.hp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.provider.Settings;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The remembered laptop. */
// ponytail: one laptop; a list when somebody really has two.
final class Link {
    static final String NO_WIFI = "HP belum tersambung ke Wi-Fi. Sambungkan ke Wi-Fi yang sama dengan laptop.";
    /** For everything that waits for the network. */
    static final ExecutorService BACK = Executors.newCachedThreadPool();

    /** Null when there is no laptop yet. */
    static volatile String name;
    static volatile String address;
    private static volatile String key;
    /** Of the certificate of the laptop. */
    private static volatile String print;
    /** The laptop has forgotten this phone. Trying again would use up the tries of a code on its screen. */
    static volatile boolean needsCode;

    private Link() { }

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences("laptop", Context.MODE_PRIVATE);
    }

    static void load(Context c) {
        if (name != null) return;
        SharedPreferences s = store(c);
        address = s.getString("address", null);
        key = s.getString("key", null);
        print = s.getString("print", null);
        // From before the encryption.
        needsCode = s.getBoolean("needsCode", false) || print == null;
        name = s.getString("name", null);
    }

    static synchronized void save(Context c, String newName, String newAddress, String newKey, String newPrint) {
        address = newAddress;
        key = newKey;
        print = newPrint;
        needsCode = false;
        name = newName;
        store(c).edit().putString("name", name).putString("address", address).putString("key", key).putString("print", print).putBoolean("needsCode", false).apply();
    }

    static synchronized void forget(Context c) {
        name = address = key = print = null;
        needsCode = false;
        store(c).edit().clear().apply();
    }

    /** Logs in with the key: the way in is new each time the laptop starts. Searches when it has another address now. */
    static Laptop open(Context c, boolean search) throws IOException {
        String wanted = name, at = address, secret = key, seal = print;
        if (wanted == null) throw new Laptop.Refused(0, "Belum ada laptop yang tersambung.");
        if (needsCode) throw new Laptop.Refused(403, "Perlu kode lagi dari laptop.");
        List<String> own = own(c);
        // Only a laptop with the right name gets the key.
        if (!wanted.equals(Laptop.hello(at, 3000))) {
            if (own.isEmpty()) throw new Laptop.Refused(0, NO_WIFI);
            List<String> found = Collections.synchronizedList(new ArrayList<>());
            if (search) Laptop.search(own, (address, name) -> { if (name.equals(wanted)) found.add(address); });
            if (found.isEmpty()) throw new IOException("gone");
            at = found.get(0);
        }
        try {
            Laptop laptop = Laptop.back(at, secret, seal);
            synchronized (Link.class) {
                if (secret.equals(key) && !at.equals(address)) save(c, wanted, at, secret, seal);
            }
            return laptop;
        } catch (Laptop.Refused e) {
            synchronized (Link.class) {
                if (e.status == 403 && secret.equals(key)) {
                    needsCode = true;
                    store(c).edit().putBoolean("needsCode", true).apply();
                }
            }
            throw e.status == 403 ? new Laptop.Refused(403, "Perlu kode lagi dari laptop.") : e;
        }
    }

    /** The own addresses on Wi-Fi, a cable or the own hotspot, never on mobile data. Empty when there are none. */
    static List<String> own(Context c) {
        ConnectivityManager net = c.getSystemService(ConnectivityManager.class);
        Network wifi = null;
        for (Network n : net.getAllNetworks()) {
            NetworkCapabilities can = net.getNetworkCapabilities(n);
            if (can != null && can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) wifi = n;
        }
        // Else Android sends everything over mobile data when the Wi-Fi has no internet.
        net.bindProcessToNetwork(wifi);
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface i : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!i.getName().matches("(wlan|swlan|ap|softap|eth|rndis|ncm|usb|bt-pan).*")) continue;
                for (InetAddress a : Collections.list(i.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) out.add(a.getHostAddress());
                }
            }
        } catch (SocketException | NullPointerException e) {
            // As if there were none.
        }
        return out;
    }

    /** How the laptop will list this phone. */
    static String device(Context c) {
        String given = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
        return given == null || given.trim().isEmpty() ? Build.MODEL : given.trim();
    }
}
