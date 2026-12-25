package id.laci.hp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.IOException;
import java.util.List;

/** Finds a laptop and asks for its code. */
public class Connect extends Activity {
    /** The chosen laptop, null while choosing. */
    private String at, who;
    private boolean noWifi, busy;
    private int turn;

    /** Straight to the code when the laptop is known but has forgotten this phone. */
    static Intent to(Context c) {
        return new Intent(c, Connect.class).putExtra("at", Link.address).putExtra("who", Link.name);
    }

    @Override protected void onCreate(Bundle old) {
        super.onCreate(old);
        setContentView(R.layout.connect);
        Ui.edges(this);
        at = old != null ? old.getString("at") : getIntent().getStringExtra("at");
        who = old != null ? old.getString("who") : getIntent().getStringExtra("who");
        findViewById(R.id.back).setOnClickListener(v -> { if (at == null) finish(); else choose(null, null); });
        findViewById(R.id.again).setOnClickListener(v -> { if (noWifi) startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); else search(); });
        findViewById(R.id.go).setOnClickListener(v -> typed());
        this.<EditText>findViewById(R.id.address).setOnEditorActionListener((v, action, event) -> { typed(); return true; });
        this.<EditText>findViewById(R.id.code).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { if (s.length() == 6) enter(s.toString()); }
        });
        choose(at, who);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("at", at);
        out.putString("who", who);
    }

    @Override protected void onResume() {
        super.onResume();
        if (at == null && noWifi) search();
    }

    private void choose(String address, String name) {
        at = address;
        who = name;
        Ui.show(findViewById(R.id.find), at == null);
        Ui.show(findViewById(R.id.enter), at != null);
        Ui.text(findViewById(R.id.title), at == null ? "Sambungkan ke laptop" : who);
        EditText code = findViewById(R.id.code);
        InputMethodManager keys = getSystemService(InputMethodManager.class);
        if (at == null) {
            keys.hideSoftInputFromWindow(code.getWindowToken(), 0);
            search();
        } else {
            turn++;
            code.setText("");
            code.requestFocus();
            code.postDelayed(() -> keys.showSoftInput(code, 0), 200);
        }
    }

    private void search() {
        int mine = ++turn;
        ViewGroup list = findViewById(R.id.list);
        list.removeAllViews();
        Ui.show(list, false);
        state("Mencari laptop...", false);
        Ui.enable(findViewById(R.id.again), false);
        Link.BACK.execute(() -> {
            List<String> own = Link.own(this);
            Laptop.search(own, (address, name) -> runOnUiThread(() -> {
                if (mine != turn) return;
                View row = Ui.row(list);
                Ui.fill(row, R.drawable.ic_laptop, name, address, false);
                row.setOnClickListener(v -> choose(address, name));
                Ui.show(list, true);
            }));
            runOnUiThread(() -> {
                if (mine != turn) return;
                noWifi = own.isEmpty();
                state(noWifi ? Link.NO_WIFI : list.getChildCount() == 0 ? "Belum ketemu laptop yang membuka Laci." : "", false);
                this.<Button>findViewById(R.id.again).setText(noWifi ? "Buka setelan Wi-Fi" : "Cari lagi");
                Ui.enable(findViewById(R.id.again), true);
            });
        });
    }

    private void state(String text, boolean bad) {
        say(findViewById(R.id.state), text, bad);
    }

    private void say(TextView v, String text, boolean bad) {
        Ui.text(v, text);
        Ui.show(v, !text.isEmpty());
        v.setTextColor(getColor(bad ? R.color.danger : R.color.muted));
    }

    private void typed() {
        String address = Laptop.address(this.<EditText>findViewById(R.id.address).getText().toString());
        if (address == null) {
            state("Alamatnya belum pas. Tulis seperti yang tampil di laptop.", true);
            return;
        }
        int mine = ++turn;
        state("Menyambungkan...", false);
        Ui.enable(findViewById(R.id.again), true);
        Link.BACK.execute(() -> {
            Link.own(this);
            String name = Laptop.hello(address, 4000);
            runOnUiThread(() -> {
                if (mine != turn) return;
                if (name != null) choose(address, name);
                else state("Tidak ada Laci di alamat itu. Cek lagi yang tampil di laptop.", true);
            });
        });
    }

    private void enter(String code) {
        if (busy) return;
        busy = true;
        String address = at, name = who;
        say(findViewById(R.id.result), "Menyambungkan...", false);
        Link.BACK.execute(() -> {
            String error = null;
            try {
                Link.own(this);
                // A known laptop may have another address by now, and the code belongs to that laptop only.
                if (!name.equals(Laptop.hello(address, 4000))) throw new IOException("gone");
                String[] in = Laptop.enter(address, code, Link.device(this));
                Link.save(getApplicationContext(), name, address, in[1], in[2]);
            } catch (IOException e) {
                error = Laptop.reason(e);
            }
            String problem = error;
            runOnUiThread(() -> {
                busy = false;
                if (problem == null) {
                    setResult(RESULT_OK);
                    finish();
                    return;
                }
                say(findViewById(R.id.result), problem, true);
                this.<EditText>findViewById(R.id.code).setText("");
            });
        });
    }
}
