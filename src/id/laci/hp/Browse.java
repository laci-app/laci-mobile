package id.laci.hp;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The folders of the laptop that this phone may see. Only looking and fetching: the laptop has no way in for more. */
public class Browse extends Activity {
    private final Handler clock = new Handler(Looper.getMainLooper());
    /** How far each folder was scrolled. */
    private final Map<String, Integer> places = new HashMap<>();
    private volatile Laptop laptop;
    private JSONArray items = new JSONArray();
    /** "Documents/Surat", or empty for the start. */
    private String at = "", asked = "";
    private boolean good;
    private int turn;
    private ListView list;
    private EditText search;
    /** A file that waits for a place, below Android 10. */
    private String[] wanted = {"", "", ""};

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return items.length(); }
        @Override public Object getItem(int i) { return items.optJSONObject(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View old, ViewGroup parent) {
            View row = old != null ? old : LayoutInflater.from(Browse.this).inflate(R.layout.row, parent, false);
            JSONObject item = items.optJSONObject(i);
            if (item == null) item = new JSONObject();
            String name = item.optString("name"), path = item.optString("path"), about = item.optString("about");
            boolean folder = item.optBoolean("folder");
            Ui.fill(row, folder ? R.drawable.ic_folder : R.drawable.ic_file, name, about, false);
            // "2,3 MB, 25 Des 09.30"; a search gives the folder instead.
            int comma = about.indexOf(", ");
            String size = asked.isEmpty() && comma > 0 ? about.substring(0, comma) : "";
            View.OnClickListener then = folder ? v -> go(path) : v -> fetch(path, name, size);
            Ui.act(row, folder ? 0 : R.drawable.ic_download, "Simpan " + name + " ke HP", then);
            row.setOnClickListener(then);
            return row;
        }
    };

    @Override protected void onCreate(Bundle old) {
        super.onCreate(old);
        Link.load(this);
        setContentView(R.layout.browse);
        Ui.edges(this);
        if (old != null) {
            at = old.getString("at", "");
            wanted = old.getStringArray("wanted");
        }
        list = findViewById(R.id.list);
        list.setClipToOutline(true);
        list.setAdapter(rows);
        search = findViewById(R.id.search);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                int mine = ++turn;
                clock.postDelayed(() -> { if (mine == turn && !query().equals(asked)) load(); }, 400);
            }
        });
        findViewById(R.id.back).setOnClickListener(v -> up());
        findViewById(R.id.again).setOnClickListener(v -> load());
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("at", at);
        out.putStringArray("wanted", wanted);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!good) load();
        tick();
    }

    @Override protected void onPause() {
        super.onPause();
        clock.removeCallbacksAndMessages(null);
    }

    @Override public void onBackPressed() { up(); }

    private String query() { return search.getText().toString().trim(); }

    private void up() {
        if (!query().isEmpty()) go(at);
        else if (at.isEmpty()) finish();
        else go(at.contains("/") ? at.substring(0, at.lastIndexOf('/')) : "");
    }

    private void go(String path) {
        if (asked.isEmpty()) places.put(at, list.getFirstVisiblePosition());
        at = path;
        search.setText("");
        load();
    }

    private void tick() {
        Transfer.showLatest(findViewById(R.id.job));
        clock.postDelayed(this::tick, 300);
    }

    private void load() {
        int mine = ++turn;
        String where = at, query = query();
        good = false;
        Ui.text(findViewById(R.id.title), at.isEmpty() ? "File di laptop" : at.substring(at.lastIndexOf('/') + 1));
        search.setHint(at.isEmpty() ? "Cari file" : "Cari di folder ini");
        // Most answers are there sooner, and then this would only flicker.
        clock.postDelayed(() -> { if (mine == turn && !good) show(new JSONArray(), query.isEmpty() ? "Membuka..." : "Mencari...", false); }, 400);
        Link.BACK.execute(() -> {
            JSONObject all = null;
            String error = "";
            try {
                String text = null;
                Laptop now = laptop;
                try {
                    if (now != null) text = now.list(where, query);
                } catch (IOException e) {
                    // Perhaps the laptop started again. Then there is a new way in.
                }
                if (text == null) {
                    now = Link.open(this, true);
                    text = now.list(where, query);
                    laptop = now;
                }
                all = new JSONObject(text);
            } catch (IOException e) {
                error = Laptop.reason(e);
            } catch (JSONException e) {
                error = "Jawaban laptop tidak dikenal. Cek Laci di laptop sudah yang terbaru.";
            }
            JSONObject news = all;
            String problem = error;
            runOnUiThread(() -> {
                if (mine != turn) return;
                // Also ends the "Membuka..." that may still wait.
                turn++;
                good = news != null;
                asked = query;
                JSONArray found = good ? news.optJSONArray("items") : null;
                if (found == null) found = new JSONArray();
                String say = !good ? problem : found.length() == 0 ? (query.isEmpty() ? "Folder ini kosong." : "Tidak ketemu.")
                        : news.optBoolean("more") ? "Masih ada yang lain. Ketik lebih lengkap." : "";
                show(found, say, !good);
                Integer place = query.isEmpty() ? places.get(where) : null;
                list.setSelection(place == null ? 0 : place);
            });
        });
    }

    private void show(JSONArray found, String say, boolean failed) {
        items = found;
        rows.notifyDataSetChanged();
        Ui.show(list, items.length() > 0);
        Ui.text(findViewById(R.id.state), say);
        Ui.show(findViewById(R.id.state), !say.isEmpty());
        Ui.show(findViewById(R.id.again), failed);
    }

    private void fetch(String path, String name, String size) {
        if (Build.VERSION.SDK_INT >= 29) {
            Transfer.fetch(this, 0, path, name, size, null);
            return;
        }
        // Before Android 10 only a permission for all files would do, or asking for the place.
        wanted = new String[] {path, name, size};
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), 1);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "HP ini tidak punya pemilih file", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        if (result == RESULT_OK && data != null && data.getData() != null) Transfer.fetch(this, 0, wanted[0], wanted[1], wanted[2], data.getData());
    }
}
