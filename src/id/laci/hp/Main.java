package id.laci.hp;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The one main screen: the laptop, what it offers, and below the things to do. */
public class Main extends Screen {
    private static final int PICK = 1, SAVE = 2;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private volatile Laptop laptop;
    private View card, folders;
    private String shown = "", note = "";
    /** Counts up when what is on its way is no longer wanted. */
    private int turn;
    /** A file that waits for a place, below Android 10. */
    private int index;
    private String name = "", size = "";

    @Override protected void onCreate(Bundle old) {
        super.onCreate(old);
        Link.load(this);
        setContentView(R.layout.main);
        Ui.edges(this);
        card = Ui.row(findViewById(R.id.laptop));
        card.setOnClickListener(v -> { if (Link.name == null || Link.needsCode) connect(); else look(true); });
        folders = Ui.row(findViewById(R.id.laptop));
        Ui.fill(folders, R.drawable.ic_folder, "File di laptop", "Documents, Downloads, dan semua drive", false);
        folders.setOnClickListener(v -> startActivity(new Intent(this, Browse.class)));
        findViewById(R.id.more).setOnClickListener(this::menu);
        findViewById(R.id.send).setOnClickListener(v -> { if (ready()) pick(); });
        findViewById(R.id.scan).setOnClickListener(v -> { if (ready()) startActivity(new Intent(this, Scan.class)); });
        findViewById(R.id.write).setOnClickListener(v -> { if (ready()) startActivity(new Intent(this, Send.class)); });
        findViewById(R.id.copy).setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Laci", note));
            // From Android 13 on the system says it.
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Tersalin", Toast.LENGTH_SHORT).show();
        });
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) oneLine();
        if (old != null) {
            index = old.getInt("index");
            name = old.getString("name", "");
            size = old.getString("size", "");
        } else if (Link.name == null) connect();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
        out.putString("name", name);
        out.putString("size", size);
    }

    @Override protected void onResume() {
        super.onResume();
        laptop = null;
        look(true);
        tick();
    }

    @Override protected void onPause() {
        super.onPause();
        turn++;
        clock.removeCallbacksAndMessages(null);
    }

    /** On its side a phone has no height to spare. */
    private void oneLine() {
        LinearLayout pair = findViewById(R.id.pair);
        View send = findViewById(R.id.send);
        ((ViewGroup) send.getParent()).removeView(send);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        place.setMarginEnd(Ui.dp(send, 8));
        pair.addView(send, 0, place);
        ((LinearLayout.LayoutParams) pair.getLayoutParams()).topMargin = 0;
    }

    private void tick() {
        Transfer.show(findViewById(R.id.jobs));
        TextView label = findViewById(R.id.jobs_label);
        Ui.show(label, !Transfer.jobs.isEmpty());
        Ui.text(label, Transfer.summary());
        clock.postDelayed(this::tick, 300);
    }

    /** Asks the laptop what it offers, and again every two seconds while this screen is open. */
    private void look(boolean search) {
        int mine = ++turn;
        Ui.show(findViewById(R.id.offered_none), shown.isEmpty() && Link.name != null);
        Ui.show(findViewById(R.id.offered_label), Link.name != null);
        Ui.show(folders, Link.name != null && !Link.needsCode);
        if (Link.name == null || Link.needsCode) {
            offer("");
            Ui.fill(card, R.drawable.ic_laptop, Link.name == null ? "Belum ada laptop" : Link.name, Link.name == null ? "Ketuk untuk menyambungkan" : "Perlu kode lagi. Ketuk untuk menyambungkan", false);
            return;
        }
        if (laptop == null && search) Ui.fill(card, R.drawable.ic_laptop, Link.name, "Menyambungkan...", false);
        Link.BACK.execute(() -> {
            String text = null, error = "";
            try {
                Laptop now = laptop;
                try {
                    if (now != null) text = now.contents();
                } catch (IOException e) {
                    // Perhaps the laptop started again. Then there is a new way in.
                }
                if (text == null) {
                    now = Link.open(this, search);
                    text = now.contents();
                    laptop = now;
                }
            } catch (IOException e) {
                laptop = null;
                error = Laptop.reason(e);
            }
            String news = text, problem = error;
            clock.post(() -> {
                if (mine != turn) return;
                if (Link.name == null || Link.needsCode) { look(false); return; }
                offer(news == null ? "" : news);
                Ui.fill(card, R.drawable.ic_laptop, Link.name, news != null ? "Tersambung" : problem, false);
                clock.postDelayed(() -> { if (mine == turn) look(false); }, 2000);
            });
        });
    }

    private void offer(String text) {
        if (text.equals(shown)) return;
        shown = text;
        LinearLayout list = findViewById(R.id.offered);
        list.removeAllViews();
        note = "";
        try {
            JSONObject all = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            note = all.optString("text");
            JSONArray files = all.optJSONArray("files");
            for (int i = 0; files != null && i < files.length(); i++) {
                JSONObject file = files.getJSONObject(i);
                int number = i;
                String name = file.getString("name"), size = file.getString("size");
                View row = Ui.row(list);
                Ui.fill(row, R.drawable.ic_file, name, size, false);
                Ui.act(row, R.drawable.ic_download, "Simpan " + name + " ke HP", v -> fetch(number, name, size));
                row.setOnClickListener(v -> fetch(number, name, size));
            }
        } catch (JSONException e) {
            // Something else than Laci; then there is just nothing to fetch.
        }
        Ui.show(list, list.getChildCount() > 0);
        Ui.show(findViewById(R.id.note_card), !note.isEmpty());
        // A very long text makes the screen slow, and only the start is visible anyway.
        ((TextView) findViewById(R.id.note)).setText(note.substring(0, Math.min(note.length(), 1000)));
        Ui.show(findViewById(R.id.offered_none), list.getChildCount() == 0 && note.isEmpty() && Link.name != null);
    }

    private void fetch(int index, String name, String size) {
        if (Build.VERSION.SDK_INT >= 29) {
            Transfer.fetch(this, index, null, name, size, null);
            return;
        }
        // Before Android 10 only a permission for all files would do, or asking for the place.
        this.index = index;
        this.name = name;
        this.size = size;
        ask(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), SAVE);
    }

    private void pick() {
        ask(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK);
    }

    private void ask(Intent intent, int what) {
        try {
            startActivityForResult(intent, what);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "HP ini belum punya aplikasi file", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (what == SAVE && data.getData() != null) Transfer.fetch(this, index, null, name, size, data.getData());
        if (what != PICK) return;
        List<Uri> uris = new ArrayList<>();
        ClipData many = data.getClipData();
        for (int i = 0; many != null && i < many.getItemCount(); i++) uris.add(many.getItemAt(i).getUri());
        if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        if (!uris.isEmpty()) Transfer.send(this, uris);
    }

    private boolean ready() {
        if (Link.name != null && !Link.needsCode) return true;
        connect();
        return false;
    }

    private void connect() {
        startActivity(Connect.to(this));
    }

    private void menu(View at) {
        PopupMenu menu = new PopupMenu(this, at, Gravity.END);
        menu.getMenu().add(0, 1, 0, Link.name == null ? "Sambungkan laptop" : "Sambungkan laptop lain");
        if (Link.name != null) menu.getMenu().add(0, 2, 0, "Lupakan laptop ini");
        SubMenu looks = menu.getMenu().addSubMenu("Tampilan");
        looks.add(1, 10 + PHONE, 0, "Ikut HP");
        looks.add(1, 10 + LIGHT, 0, "Terang");
        looks.add(1, 10 + DARK, 0, "Gelap");
        looks.setGroupCheckable(1, true, true);
        looks.findItem(10 + chosen(this)).setChecked(true);
        menu.setOnMenuItemClickListener(item -> {
            if (item.hasSubMenu()) return false;
            if (item.getItemId() >= 10) choose(item.getItemId() - 10);
            else if (item.getItemId() == 1) startActivity(new Intent(this, Connect.class));
            else new AlertDialog.Builder(this).setTitle("Lupakan " + Link.name + "?").setMessage("Untuk menyambungkan lagi nanti perlu kode dari laptop.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Lupakan", (dialog, which) -> { Link.forget(this); laptop = null; look(false); })
                    .show();
            return true;
        });
        menu.show();
    }
}
