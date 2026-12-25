package id.laci.hp;

import android.app.Activity;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

/** What the screens share. */
final class Ui {
    private Ui() { }

    /** From Android 15 on an app draws below the system bars, so the root keeps them free. Lines do not get wider than 600dp. */
    static void edges(Activity a) {
        View root = a.findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                left = i.left; top = i.top; right = i.right; bottom = i.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight(); bottom = insets.getSystemWindowInsetBottom();
            }
            int spare = Math.max(0, dp(v, v.getResources().getConfiguration().screenWidthDp - 600) / 2);
            v.setPadding(Math.max(left, spare), top, Math.max(right, spare), bottom);
            return insets;
        });
    }

    static int dp(View v, float n) {
        return Math.round(n * v.getResources().getDisplayMetrics().density);
    }

    static View row(ViewGroup list) {
        View row = LayoutInflater.from(list.getContext()).inflate(R.layout.row, list, false);
        list.addView(row);
        list.setClipToOutline(true);
        return row;
    }

    static void fill(View row, int icon, CharSequence name, CharSequence about, boolean bad) {
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        text(row.findViewById(R.id.name), name);
        TextView small = row.findViewById(R.id.about);
        text(small, about);
        small.setTextColor(row.getContext().getColor(bad ? R.color.danger : R.color.muted));
        show(small, about.length() > 0);
    }

    /** The button at the end of a row, or none with icon 0. */
    static void act(View row, int icon, String label, View.OnClickListener then) {
        ImageButton act = row.findViewById(R.id.act);
        show(act, icon != 0);
        if (icon != 0) act.setImageResource(icon);
        act.setContentDescription(label);
        act.setOnClickListener(then);
    }

    /** Setting the same text again would make a screen reader start over. */
    static void text(TextView v, CharSequence text) {
        if (!text.toString().contentEquals(v.getText())) v.setText(text);
    }

    static void show(View v, boolean on) {
        v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    static void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1 : 0.45f);
    }
}
