package id.laci.hp;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Photographs a paper, page by page. The laptop straightens the pages and makes the PDF. */
public class Scan extends Activity {
    private static final int EMPTY = 0, PHOTO = 1, SENT = 2, MADE = 3;
    /** Enough for sharp letters on A4. */
    private static final int LONGEST = 2600;

    /** Stays when this screen is closed halfway: the pages are still on the laptop. */
    private static int pages;

    private Corners corners;
    private int step;
    private String message = "";
    private boolean bad, busy;
    /** Of the photo that was asked for last; Android may bring a new one right after it brought back the old. */
    private int turn;

    @Override protected void onCreate(Bundle old) {
        super.onCreate(old);
        Link.load(this);
        setContentView(R.layout.scan);
        Ui.edges(this);
        corners = findViewById(R.id.corners);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.first).setOnClickListener(v -> {
            if (step == PHOTO) sendPage();
            else if (step == SENT) makePdf();
            else if (step == MADE) finish();
            else photograph();
        });
        findViewById(R.id.second).setOnClickListener(v -> photograph());
        if (old != null) {
            step = old.getInt("step");
            pages = Math.max(pages, old.getInt("pages"));
            message = old.getString("message", "");
            if (step == PHOTO) {
                corners.at = old.getFloatArray("corners");
                load(false);
            }
        } else if (pages > 0) go(SENT, pages + " halaman sudah di laptop, belum jadi PDF.", false);
        else photograph();
        draw();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("step", step);
        out.putInt("pages", pages);
        out.putString("message", message);
        out.putFloatArray("corners", corners.at);
    }

    private void go(int to, String say, boolean wrong) {
        step = to;
        message = say;
        bad = wrong;
        draw();
    }

    private void draw() {
        TextView state = findViewById(R.id.state);
        Ui.text(state, message);
        state.setTextColor(getColor(bad ? R.color.danger : R.color.fg));
        corners.setVisibility(step == PHOTO ? View.VISIBLE : View.INVISIBLE);
        Button first = findViewById(R.id.first), second = findViewById(R.id.second);
        first.setText(step == PHOTO ? "Pakai foto ini" : step == SENT ? "Jadikan PDF" : step == MADE ? "Selesai" : "Buka kamera");
        second.setText(step == PHOTO ? "Foto ulang" : step == SENT ? "Tambah halaman" : "Foto dokumen lain");
        Ui.show(second, step != EMPTY);
        Ui.enable(first, !busy);
        Ui.enable(second, !busy);
    }

    private void photograph() {
        Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, Photo.URI)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        camera.setClipData(ClipData.newRawUri("", Photo.URI));
        try {
            startActivityForResult(camera, 1);
        } catch (ActivityNotFoundException | SecurityException e) {
            go(step, "Kamera HP tidak bisa dibuka.", true);
        }
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        if (result == RESULT_OK) load(true);
        else if (step == EMPTY) finish();
    }

    private File page() {
        return new File(getCacheDir(), "halaman.jpg");
    }

    /** Shows the page, made from a fresh photo or as it was before Android ended the app. */
    private void load(boolean fresh) {
        int mine = ++turn;
        busy = true;
        go(PHOTO, "Menyiapkan foto...", false);
        Link.BACK.execute(() -> {
            Bitmap made = null;
            try {
                if (fresh) {
                    made = upright(Photo.file(this));
                    try (OutputStream out = new FileOutputStream(page())) {
                        if (!made.compress(Bitmap.CompressFormat.JPEG, 90, out)) made = null;
                    }
                    Photo.file(this).delete();
                } else made = BitmapFactory.decodeFile(page().getPath());
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                made = null;
            }
            Bitmap photo = made;
            runOnUiThread(() -> {
                if (mine != turn) return;
                busy = false;
                if (photo == null) { go(pages > 0 ? SENT : EMPTY, "Foto ini tidak bisa dibuka. Coba foto lagi.", true); return; }
                corners.show(photo, fresh);
                go(PHOTO, "Geser titiknya ke sudut kertas.", false);
            });
        });
    }

    /** Not too large, and turned the way it was held: the camera only writes down how. */
    private static Bitmap upright(File file) throws IOException {
        BitmapFactory.Options how = new BitmapFactory.Options();
        how.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), how);
        how.inSampleSize = 1;
        while (Math.max(how.outWidth, how.outHeight) / (how.inSampleSize * 2) >= LONGEST) how.inSampleSize *= 2;
        how.inJustDecodeBounds = false;
        Bitmap raw = BitmapFactory.decodeFile(file.getPath(), how);
        if (raw == null) throw new IOException("no photo");
        Matrix turn = new Matrix();
        switch (new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: turn.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: turn.postRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: turn.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: turn.postRotate(90); turn.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: turn.postRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: turn.postRotate(270); turn.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: turn.postRotate(270); break;
            default:
        }
        float scale = Math.min(1, (float) LONGEST / Math.max(raw.getWidth(), raw.getHeight()));
        turn.postScale(scale, scale);
        return Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), turn, true);
    }

    private interface Work {
        /** Gives what the screen has to do next. */
        Runnable with(Laptop laptop) throws IOException;
    }

    private void work(String say, Work work) {
        int from = step;
        busy = true;
        go(step, say, false);
        Link.BACK.execute(() -> {
            Runnable next;
            try {
                next = work.with(Link.open(this, true));
            } catch (Laptop.Refused e) {
                next = () -> {
                    // The laptop started again and lost the pages, or somebody else made the PDF.
                    boolean lost = from == SENT && e.status == 400;
                    if (lost) pages = 0;
                    go(lost ? EMPTY : from, e.getMessage(), true);
                };
            } catch (IOException e) {
                next = () -> go(from, Laptop.reason(e), true);
            }
            Runnable then = next;
            runOnUiThread(() -> { busy = false; then.run(); });
        });
    }

    private void sendPage() {
        float[] at = corners.at.clone();
        int before = pages;
        work("Merapikan halaman...", laptop -> {
            int now;
            try (InputStream in = new FileInputStream(page())) {
                if (before == 0) laptop.fresh();
                now = laptop.page(in, page().length(), at);
            }
            return () -> {
                pages = now;
                page().delete();
                go(SENT, now + " halaman sudah di laptop.", false);
            };
        });
    }

    private void makePdf() {
        work("Membuat PDF...", laptop -> {
            String name = laptop.pdf();
            return () -> {
                pages = 0;
                go(MADE, name + " sudah ada di laptop.", false);
            };
        });
    }
}
