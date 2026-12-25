package id.laci.hp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.ProgressBar;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Carries files one after another, also when the app is not on screen. The screens look at `jobs`. */
public class Transfer extends Service {
    static final int WAITING = 0, BUSY = 1, DONE = 2, FAILED = 3, STOPPED = 4;
    // ponytail: rows are plain views; a list that reuses them when somebody misses the rest.
    private static final int MOST_ROWS = 60;

    static final class Job {
        /** The file to send, or where the fetched one goes. Null until that place is made. */
        volatile Uri uri;
        final boolean sending;
        volatile String name = "File";
        /** Only for fetching: the number and the size as the laptop gives them. */
        int index;
        /** Instead of the number, for a file out of a folder of the laptop. */
        String path;
        String size = "";
        volatile int phase;
        volatile boolean stop;
        volatile long done, total = -1;
        volatile String error = "";
        volatile Laptop laptop;

        Job(boolean sending, Uri uri) {
            this.sending = sending;
            this.uri = uri;
        }

        boolean open() { return phase == WAITING || phase == BUSY; }
    }

    /** Changed on the main thread only, by replacing it, so the worker can read it. */
    static volatile List<Job> jobs = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private Thread worker;
    private long told;

    static boolean active() {
        for (Job job : jobs) if (job.open()) return true;
        return false;
    }

    static void send(Context c, List<Uri> uris) {
        List<Job> add = new ArrayList<>();
        for (Uri uri : uris) add.add(new Job(true, uri));
        start(c, add);
        // So the ones that wait already have their names.
        Context app = c.getApplicationContext();
        Link.BACK.execute(() -> { for (Job job : add) job.name = nameOf(app, job.uri); });
    }

    /** `target` only below Android 10, where the user has to point out the place. */
    static void fetch(Context c, int index, String path, String name, String size, Uri target) {
        Job job = new Job(false, target);
        job.index = index;
        job.path = path;
        job.name = name;
        job.size = size;
        start(c, Collections.singletonList(job));
    }

    private static void start(Context c, List<Job> add) {
        // Results of before go away when something new starts.
        List<Job> all = active() ? new ArrayList<>(jobs) : new ArrayList<>();
        all.addAll(add);
        jobs = all;
        run(c, add);
    }

    private static void run(Context c, List<Job> add) {
        Intent intent = new Intent(c, Transfer.class);
        ClipData clip = null;
        for (Job job : add) {
            if (!job.sending) continue;
            if (clip == null) clip = ClipData.newRawUri("", job.uri);
            else clip.addItem(new ClipData.Item(job.uri));
        }
        if (clip != null) {
            // So the files can still be read when the screen that got them is closed.
            intent.setClipData(clip);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try {
            c.startForegroundService(intent);
        } catch (RuntimeException e) {
            // No right to lend a file (any more), or more files than one message can hold.
            for (Job job : add) fail(job, "File tidak bisa dibuka. Pilih lagi, sedikit demi sedikit.");
        }
    }

    static void stop(Job job) {
        job.stop = true;
        if (job.phase == WAITING) job.phase = STOPPED;
        Laptop laptop = job.laptop;
        if (laptop != null) Link.BACK.execute(laptop::stop);
    }

    static void stopAll() {
        for (Job job : jobs) if (job.open()) stop(job);
    }

    private static void fail(Job job, String error) {
        job.error = error;
        job.phase = FAILED;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager notes = getSystemService(NotificationManager.class);
        notes.createNotificationChannel(new NotificationChannel("kirim", "Kirim dan ambil file", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note("Menyiapkan...", 0, 0));
        run();
        return START_NOT_STICKY;
    }

    /** Android gives this kind of work six hours. */
    @Override public void onTimeout(int id, int type) {
        stopAll();
        stopSelf();
    }

    private void run() {
        if (worker != null) return;
        worker = new Thread(() -> {
            PowerManager.WakeLock awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "laci:kirim");
            awake.setReferenceCounted(false);
            for (Job job; (job = next()) != null; ) {
                awake.acquire(60 * 60 * 1000L);
                work(job);
            }
            awake.release();
            MAIN.post(() -> {
                worker = null;
                // Something may have been added in between.
                if (next() != null) run();
                else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); }
            });
        });
        worker.start();
    }

    private static Job next() {
        for (Job job : jobs) if (job.phase == WAITING) return job;
        return null;
    }

    private void work(Job job) {
        job.phase = BUSY;
        try {
            if (job.sending) job.name = nameOf(this, job.uri);
            tell(job);
            // A place that the user pointed out is gone after the first try.
            for (int left = job.sending || job.uri == null ? 2 : 0; ; left--) {
                try {
                    job.laptop = Link.open(this, true);
                    if (job.stop) throw new IOException("stopped");
                    if (job.sending) give(job); else take(job);
                    break;
                } catch (Laptop.Refused | FileNotFoundException e) {
                    throw e;
                } catch (IOException e) {
                    // Busy Wi-Fi drops a connection now and then. From the start again, before bothering anyone.
                    if (job.stop || left == 0) throw e;
                    job.done = 0;
                    SystemClock.sleep(1500);
                }
            }
            job.phase = DONE;
        } catch (IOException | RuntimeException e) {
            if (job.stop) { job.phase = STOPPED; return; }
            String error = Laptop.reason(e);
            boolean gone = !(e instanceof Laptop.Refused) || ((Laptop.Refused) e).status == 403 || error.equals(Link.NO_WIFI);
            // The app that lends the file can throw anything.
            if (e instanceof RuntimeException || e instanceof FileNotFoundException) {
                error = "File ini tidak bisa dibuka.";
                gone = false;
            }
            fail(job, error);
            // The others would only wait for the same.
            if (gone) for (Job other : jobs) if (other.phase == WAITING) fail(other, error);
        } finally {
            job.laptop = null;
        }
    }

    private Laptop.Progress progress(Job job) {
        return done -> {
            if (job.stop) throw new IOException("stopped");
            job.done = done;
            if (System.currentTimeMillis() - told > 1000) tell(job);
        };
    }

    private void give(Job job) throws IOException {
        // Only files that another app lends. A path could point at the key of this app itself.
        if (!"content".equals(job.uri.getScheme())) throw new Laptop.Refused(0, "File ini tidak bisa dibuka.");
        File copy = null;
        try (AssetFileDescriptor file = getContentResolver().openAssetFileDescriptor(job.uri, "r")) {
            if (file == null) throw new Laptop.Refused(0, "File ini tidak bisa dibuka.");
            long size = file.getLength();
            if (size < 0) {
                // The laptop wants to know the size first, and this app does not tell it: from a cloud, for example.
                copy = File.createTempFile("kirim", null, getCacheDir());
                try (InputStream in = file.createInputStream(); OutputStream out = new FileOutputStream(copy)) {
                    byte[] buffer = new byte[128 << 10];
                    for (int n; (n = in.read(buffer)) >= 0; ) {
                        if (job.stop) throw new IOException("stopped");
                        out.write(buffer, 0, n);
                    }
                } catch (IOException e) {
                    if (job.stop) throw e;
                    throw new Laptop.Refused(0, "File ini tidak bisa dibaca sampai habis.");
                }
                size = copy.length();
            }
            job.total = size;
            try (InputStream in = copy == null ? file.createInputStream() : new FileInputStream(copy)) {
                job.laptop.file(job.name, in, size, progress(job));
            }
        } finally {
            if (copy != null) copy.delete();
        }
    }

    private void take(Job job) throws IOException {
        ContentResolver files = getContentResolver();
        boolean pick = job.uri != null;
        if (!pick) {
            int dot = job.name.lastIndexOf('.');
            String type = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(job.name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
            ContentValues row = new ContentValues();
            row.put(MediaStore.MediaColumns.DISPLAY_NAME, job.name);
            row.put(MediaStore.MediaColumns.MIME_TYPE, type == null ? "application/octet-stream" : type);
            row.put(MediaStore.MediaColumns.IS_PENDING, 1);
            job.uri = files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row);
            if (job.uri == null) throw new Laptop.Refused(0, "Tidak bisa disimpan. Cek penyimpanan HP masih cukup.");
        }
        boolean good = false;
        try {
            try (OutputStream out = files.openOutputStream(job.uri, "w")) {
                if (out == null) throw new Laptop.Refused(0, "Tidak bisa disimpan. Cek penyimpanan HP masih cukup.");
                if (job.path != null) job.laptop.fetch(job.path, job.name, out, progress(job));
                else job.laptop.fetch(job.index, job.name, out, progress(job));
            }
            if (!pick) {
                ContentValues row = new ContentValues();
                row.put(MediaStore.MediaColumns.IS_PENDING, 0);
                files.update(job.uri, row, null, null);
            }
            good = true;
        } finally {
            if (!good) {
                // Half a file looks like a whole one.
                try {
                    if (pick) DocumentsContract.deleteDocument(files, job.uri);
                    else files.delete(job.uri, null, null);
                } catch (IOException | RuntimeException e) {
                    // Then it stays; the row already says that it failed.
                }
                job.uri = null;
            }
        }
    }

    private void tell(Job job) {
        told = System.currentTimeMillis();
        getSystemService(NotificationManager.class).notify(1, note(job.name, (int) (job.total > 0 ? job.done * 100 / job.total : 0), job.total > 0 ? 100 : 0));
    }

    // ponytail: without asking for POST_NOTIFICATIONS; Android 13+ then keeps this in the list of active apps only.
    private Notification note(String text, int done, int of) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "kirim").setSmallIcon(R.drawable.ic_download).setContentTitle("Laci").setContentText(text)
                .setProgress(of, done, of == 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build();
    }

    static String nameOf(Context c, Uri uri) {
        try (Cursor row = c.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && row.getString(0) != null) return row.getString(0);
        } catch (RuntimeException e) {
            // Another app answered badly. The last part of the address will do.
        }
        return uri.getLastPathSegment() == null ? "file" : uri.getLastPathSegment();
    }

    /** Draws the jobs into a card. For a clock that calls it a few times a second. */
    static void show(ViewGroup list) {
        List<Job> shown = jobs;
        if (shown.size() > MOST_ROWS) {
            shown = new ArrayList<>();
            for (Job job : jobs) if (job.phase != DONE && shown.size() < MOST_ROWS) shown.add(job);
        }
        show(list, shown);
    }

    /** Only the file that is on its way out of a folder of the laptop, or the last one. */
    static void showLatest(ViewGroup list) {
        Job latest = null;
        for (Job job : jobs) if (job.path != null && (latest == null || !latest.open())) latest = job;
        show(list, latest == null ? Collections.emptyList() : Collections.singletonList(latest));
    }

    private static void show(ViewGroup list, List<Job> shown) {
        Ui.show(list, !shown.isEmpty());
        while (list.getChildCount() > shown.size()) list.removeViewAt(list.getChildCount() - 1);
        for (int i = 0; i < shown.size(); i++) {
            Job job = shown.get(i);
            View row = i < list.getChildCount() ? list.getChildAt(i) : Ui.row(list);
            int phase = job.phase;
            // The clicks belong to the job of this moment.
            int state = System.identityHashCode(job) * 8 + phase;
            Ui.fill(row, phase == DONE ? R.drawable.ic_check : job.sending ? R.drawable.ic_file : R.drawable.ic_download, job.name, words(list.getContext(), job), phase == FAILED);
            ProgressBar bar = row.findViewById(R.id.bar);
            Ui.show(bar, phase == BUSY && job.total > 0);
            if (job.total > 0) bar.setProgress((int) (job.done * 100 / job.total));
            if (Integer.valueOf(state).equals(row.getTag())) continue;
            row.setTag(state);
            if (job.open()) Ui.act(row, R.drawable.ic_close, "Batalkan " + job.name, v -> stop(job));
            else if (phase == FAILED && (job.sending || Build.VERSION.SDK_INT >= 29)) Ui.act(row, R.drawable.ic_again, "Coba lagi " + job.name, v -> again(v.getContext(), job));
            else Ui.act(row, 0, "", null);
            boolean opens = phase == DONE && !job.sending;
            row.setOnClickListener(opens ? v -> open(v.getContext(), job.uri) : null);
            row.setClickable(opens);
        }
    }

    /** "3 dari 12 sudah sampai", for above the card. */
    static String summary() {
        int done = 0;
        for (Job job : jobs) if (job.phase == DONE) done++;
        return jobs.size() < 2 ? "Baru saja" : done + " dari " + jobs.size() + " selesai";
    }

    private static String words(Context c, Job job) {
        switch (job.phase) {
            case WAITING: return "Menunggu";
            case DONE: return job.sending ? "Sampai di laptop" : "Tersimpan di HP. Ketuk untuk membuka";
            case FAILED: return job.error;
            case STOPPED: return "Dibatalkan";
            default:
                if (job.done == 0) return "Menyambungkan...";
                // The laptop does not say how many bytes come, only a size to read.
                return job.total > 0 ? job.done * 100 / job.total + "%" : Formatter.formatShortFileSize(c, job.done) + (job.size.isEmpty() ? "" : " dari " + job.size);
        }
    }

    private static void again(Context c, Job job) {
        job.stop = false;
        job.done = 0;
        job.total = -1;
        job.phase = WAITING;
        run(c, Collections.singletonList(job));
    }

    private static void open(Context c, Uri uri) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, c.getContentResolver().getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(c, "Belum ada aplikasi untuk membuka file ini", Toast.LENGTH_LONG).show();
        }
    }
}
