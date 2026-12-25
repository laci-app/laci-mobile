package id.laci.hp;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What another app shares, or a text to write. Nothing leaves before the button is pressed. */
public class Send extends Activity {
    private static final int CONNECT = 1, MOST_NAMES = 60;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final List<Uri> uris = new ArrayList<>();
    private View card;
    private EditText text;
    /** Started: the files are with Transfer. Finished: the button closes this screen. */
    private boolean started, finished;

    @Override protected void onCreate(Bundle old) {
        super.onCreate(old);
        Link.load(this);
        setContentView(R.layout.send);
        Ui.edges(this);
        card = Ui.row(findViewById(R.id.laptop));
        card.setOnClickListener(v -> { if (Link.name == null || Link.needsCode) connect(); else greet(); });
        text = findViewById(R.id.text);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.send).setOnClickListener(v -> send());
        findViewById(R.id.stop).setOnClickListener(v -> Transfer.stopAll());
        started = old != null && old.getBoolean("started");
        if (started && Transfer.jobs.isEmpty()) {
            // Android ended the app in the meantime.
            finish();
            return;
        }
        boolean unreadable = read(getIntent());
        if (uris.isEmpty()) {
            Ui.show(text, !unreadable);
            Ui.text(findViewById(R.id.label), unreadable ? "File ini tidak bisa dibuka." : "Teks atau tautan");
            Ui.enable(findViewById(R.id.send), !unreadable);
        } else if (!started) names();
        if (old == null && (Link.name == null || Link.needsCode)) connect();
        else greet();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("started", started);
    }

    @Override protected void onResume() {
        super.onResume();
        tick();
    }

    @Override protected void onPause() {
        super.onPause();
        clock.removeCallbacksAndMessages(null);
    }

    /** True when there was a file, but not one that this app may have. */
    private boolean read(Intent intent) {
        boolean other = false;
        try {
            List<Uri> given = new ArrayList<>();
            if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                List<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (many != null) given.addAll(many);
            } else if (intent.hasExtra(Intent.EXTRA_STREAM)) given.add(intent.getParcelableExtra(Intent.EXTRA_STREAM));
            for (Uri uri : given) {
                if (uri != null && "content".equals(uri.getScheme())) uris.add(uri);
                else other = true;
            }
            CharSequence words = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (uris.isEmpty() && words != null) {
                text.setText(words.toString());
                // A long text does not fit in the state that Android keeps; the intent still has it.
                text.setSaveEnabled(words.length() < 50000);
            }
        } catch (RuntimeException e) {
            // Any app can start this screen, with anything in it.
            other = true;
        }
        return other && uris.isEmpty();
    }

    private void names() {
        Ui.text(findViewById(R.id.label), uris.size() == 1 ? "1 file" : uris.size() + " file" + (uris.size() > MOST_NAMES ? ", ini " + MOST_NAMES + " yang pertama" : ""));
        Link.BACK.execute(() -> {
            List<String> names = new ArrayList<>();
            for (Uri uri : uris.subList(0, Math.min(uris.size(), MOST_NAMES))) names.add(Transfer.nameOf(this, uri));
            runOnUiThread(() -> {
                if (started) return;
                ViewGroup list = findViewById(R.id.list);
                for (String name : names) Ui.fill(Ui.row(list), R.drawable.ic_file, name, "", false);
                Ui.show(list, true);
            });
        });
    }

    /** Already looks for the laptop, so a problem shows before the button is pressed. */
    private void greet() {
        String name = Link.name == null ? "Belum ada laptop" : Link.name;
        if (Link.name == null || Link.needsCode) {
            Ui.fill(card, R.drawable.ic_laptop, name, Link.name == null ? "Ketuk untuk menyambungkan" : "Perlu kode lagi. Ketuk untuk menyambungkan", false);
            return;
        }
        Ui.fill(card, R.drawable.ic_laptop, name, "Menyambungkan...", false);
        Link.BACK.execute(() -> {
            String state = "Tersambung";
            try {
                Link.open(this, true);
            } catch (IOException e) {
                state = Laptop.reason(e);
            }
            String now = state;
            runOnUiThread(() -> Ui.fill(card, R.drawable.ic_laptop, name, now, false));
        });
    }

    private void connect() {
        startActivityForResult(Connect.to(this), CONNECT);
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        greet();
    }

    private void send() {
        if (finished) { finish(); return; }
        if (Link.name == null || Link.needsCode) { connect(); return; }
        if (!uris.isEmpty()) {
            started = true;
            this.<ViewGroup>findViewById(R.id.list).removeAllViews();
            Transfer.send(this, uris);
            clock.removeCallbacksAndMessages(null);
            tick();
            return;
        }
        String words = text.getText().toString();
        if (words.trim().isEmpty()) { text.requestFocus(); return; }
        Button send = findViewById(R.id.send);
        Ui.enable(send, false);
        say("Mengirim...", false);
        Link.BACK.execute(() -> {
            String error = null;
            try {
                Link.open(this, true).text(words);
            } catch (IOException e) {
                error = Laptop.reason(e);
            }
            String problem = error;
            runOnUiThread(() -> {
                Ui.enable(send, true);
                say(problem == null ? "Sampai. Tinggal tempel di laptop." : problem, problem != null);
                if (problem != null) return;
                finished = true;
                text.setEnabled(false);
                send.setText("Selesai");
            });
        });
    }

    private void say(String words, boolean bad) {
        TextView v = findViewById(R.id.result);
        Ui.show(v, true);
        v.setText(words);
        v.setTextColor(getColor(bad ? R.color.danger : R.color.fg));
    }

    private void tick() {
        if (!started) return;
        Transfer.show(findViewById(R.id.list));
        Ui.text(findViewById(R.id.label), Transfer.jobs.size() == 1 ? "1 file" : Transfer.summary());
        boolean active = Transfer.active();
        finished = !active;
        Ui.show(findViewById(R.id.stop), active);
        Ui.show(findViewById(R.id.send), !active);
        this.<Button>findViewById(R.id.send).setText("Selesai");
        clock.postDelayed(this::tick, 300);
    }
}
