package id.laci.hp;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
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
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The folders of the laptop that this phone may see. Only looking and fetching: the laptop has no way in for more. */
public class Browse extends Screen {
    private final Handler clock = new Handler(Looper.getMainLooper());
    /** How far each folder was scrolled: the first row, and where it starts. Also the results that Back goes to. */
    private final Map<String, int[]> places = new HashMap<>();
    private volatile Laptop laptop;
    private JSONArray items = new JSONArray();
    /** "Documents/Surat", or empty for the start. */
    private String at = "", asked = "";
    /** Searches that a folder was opened out of, three texts each: where, the words, and that folder. */
    private ArrayList<String> searches = new ArrayList<>();
    private boolean good;
    private int turn;
    private ListView list;
    private EditText search;
    /** The first screen, when the laptop says what was opened lately. An older laptop does not. */
    private View home;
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
            // A search gives the folder instead.
            String size = asked.isEmpty() ? size(about) : "";
            View.OnClickListener then = folder ? v -> enter(path) : v -> fetch(path, name, size);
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
            searches = old.getStringArrayList("searches");
        }
        list = findViewById(R.id.list);
        list.setClipToOutline(true);
        list.setAdapter(rows);
        home = findViewById(R.id.home);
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
        out.putStringArrayList("searches", searches);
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
        int last = searches.size() - 1;
        if (!query().isEmpty()) go(at);
        else if (last > 0 && searches.get(last).equals(at)) {
            at = searches.get(last - 2);
            asked = "";
            search.setText(searches.get(last - 1));
            search.setSelection(search.length());
            forget();
            load();
        } else if (at.isEmpty()) finish();
        else go(at.contains("/") ? at.substring(0, at.lastIndexOf('/')) : "");
    }

    private void go(String path) {
        if (asked.isEmpty()) places.put(at, place());
        while (!searches.isEmpty() && !Laptop.within(path, searches.get(searches.size() - 1))) forget();
        at = path;
        asked = "";
        search.setText("");
        load();
    }

    /** A folder out of the list. Out of results, Back comes here again. */
    private void enter(String path) {
        String from = at, words = asked;
        if (!words.isEmpty()) places.put(from + "\n" + words, place());
        go(path);
        if (!words.isEmpty()) Collections.addAll(searches, from, words, path);
    }

    private void forget() {
        searches.subList(searches.size() - 3, searches.size()).clear();
    }

    private int[] place() {
        View first = list.getChildAt(0);
        return new int[] {list.getFirstVisiblePosition(), first == null ? 0 : first.getTop()};
    }

    private void tick() {
        Transfer.showLatest(findViewById(R.id.job));
        clock.postDelayed(this::tick, 300);
    }

    private void load() {
        int mine = ++turn;
        String where = at, query = query();
        good = false;
        Ui.text(findViewById(R.id.title), at.isEmpty() ? "File di laptop" : Laptop.last(at));
        showPath();
        search.setHint(at.isEmpty() ? "Cari di seluruh laptop" : "Cari di folder ini");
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
                error = "Laci di laptop tidak cocok dengan versi di HP ini. Coba update dua-duanya.";
            }
            JSONObject news = all;
            String problem = error;
            runOnUiThread(() -> {
                if (mine != turn) return;
                // Also ends the "Membuka..." that may still wait.
                turn++;
                good = news != null;
                asked = query;
                if (good && where.isEmpty() && query.isEmpty() && news.has("recent")) {
                    show(new JSONArray(), "", false);
                    showHome(news);
                    return;
                }
                JSONArray found = good ? news.optJSONArray("items") : null;
                if (found == null) found = new JSONArray();
                String say = !good ? problem : found.length() == 0 ? (query.isEmpty() ? "Folder ini kosong." : "Tidak ketemu.")
                        : news.optBoolean("more") ? "Masih ada yang lain. Ketik lebih lengkap." : "";
                show(found, say, !good);
                // The place in results counts once: the same words typed again start at the top.
                int[] place = query.isEmpty() ? places.get(where) : places.remove(where + "\n" + query);
                list.setSelectionFromTop(place == null ? 0 : place[0], place == null ? 0 : place[1]);
            });
        });
    }

    private void show(JSONArray found, String say, boolean failed) {
        items = found;
        rows.notifyDataSetChanged();
        Ui.show(list, items.length() > 0);
        Ui.show(home, false);
        Ui.text(findViewById(R.id.state), say);
        Ui.show(findViewById(R.id.state), !say.isEmpty());
        Ui.show(findViewById(R.id.again), failed);
    }

    /** What was opened lately, then the folders, and the drives last. */
    private void showHome(JSONObject news) {
        LinearLayout recent = findViewById(R.id.recent), drives = findViewById(R.id.drives);
        GridLayout folders = findViewById(R.id.folders);
        recent.removeAllViews();
        folders.removeAllViews();
        drives.removeAllViews();
        for (JSONObject item : each(news, "recent")) {
            String name = item.optString("name"), path = item.optString("path"), size = size(item.optString("about"));
            View row = Ui.row(recent);
            String folder = Laptop.last(path.substring(0, Math.max(0, path.lastIndexOf('/'))));
            Ui.fill(row, R.drawable.ic_file, name, size + ", di " + folder, false);
            View.OnClickListener then = v -> fetch(path, name, size);
            Ui.act(row, R.drawable.ic_download, "Simpan " + name + " ke HP", then);
            row.setOnClickListener(then);
        }
        List<JSONObject> places = each(news, "items");
        places.addAll(each(news, "pins"));
        for (JSONObject item : places) {
            String name = item.optString("name"), path = item.optString("path");
            View place;
            if (path.endsWith(":")) {
                place = Ui.row(drives);
                Ui.fill(place, R.drawable.ic_drive, name, "", false);
            } else {
                place = LayoutInflater.from(this).inflate(R.layout.tile, folders, false);
                ((TextView) place.findViewById(R.id.name)).setText(name);
                folders.addView(place);
            }
            place.setOnClickListener(v -> go(path));
        }
        Ui.show(findViewById(R.id.recent_label), recent.getChildCount() > 0);
        Ui.show(recent, recent.getChildCount() > 0);
        Ui.show(findViewById(R.id.drives_label), drives.getChildCount() > 0);
        Ui.show(drives, drives.getChildCount() > 0);
        Ui.show(home, true);
    }

    private static List<JSONObject> each(JSONObject news, String key) {
        List<JSONObject> all = new ArrayList<>();
        JSONArray from = news.optJSONArray(key);
        for (int i = 0; from != null && i < from.length(); i++) if (from.optJSONObject(i) != null) all.add(from.optJSONObject(i));
        return all;
    }

    /** "2,3 MB" of "2,3 MB, 25 Des 09.30". */
    private static String size(String about) {
        int comma = about.indexOf(", ");
        return comma > 0 ? about.substring(0, comma) : "";
    }

    /** Where we are, each part a way back. */
    private void showPath() {
        HorizontalScrollView path = findViewById(R.id.path);
        LinearLayout parts = findViewById(R.id.parts);
        parts.removeAllViews();
        Ui.show(path, !at.isEmpty());
        for (String step : Laptop.steps(at)) {
            TextView part = (TextView) LayoutInflater.from(this).inflate(R.layout.part, parts, false);
            part.setText(step.isEmpty() ? "Laptop" : Laptop.last(step));
            if (step.equals(at)) {
                part.setTextColor(getColor(R.color.fg));
                part.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            } else {
                part.setOnClickListener(v -> go(step));
            }
            if (!step.isEmpty()) {
                TextView line = new TextView(this);
                line.setText("/");
                line.setTextColor(getColor(R.color.muted));
                line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                parts.addView(line);
            }
            parts.addView(part);
        }
        // The end matters most when it does not fit.
        path.post(() -> path.scrollTo(parts.getWidth(), 0));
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
            Toast.makeText(this, "HP ini belum punya aplikasi file", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        if (result == RESULT_OK && data != null && data.getData() != null) Transfer.fetch(this, 0, wanted[0], wanted[1], wanted[2], data.getData());
    }
}
