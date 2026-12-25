package id.laci.hp;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

/** Every screen: light or dark as chosen in the menu, or as the phone. */
abstract class Screen extends Activity {
    /** What can be chosen, with the numbers that UiModeManager has for them. */
    static final int PHONE = UiModeManager.MODE_NIGHT_AUTO, LIGHT = UiModeManager.MODE_NIGHT_NO, DARK = UiModeManager.MODE_NIGHT_YES;

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences("tampilan", Context.MODE_PRIVATE);
    }

    static int chosen(Context c) {
        return store(c).getInt("tema", PHONE);
    }

    void choose(int look) {
        store(this).edit().putInt("tema", look).apply();
        // From Android 12 on the system remembers it too, and then also its start screen has the right colors.
        if (Build.VERSION.SDK_INT >= 31) getSystemService(UiModeManager.class).setApplicationNightMode(look);
        else recreate();
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        int look = chosen(base);
        if (Build.VERSION.SDK_INT >= 31 || look == PHONE) return;
        // Only this one thing; size and direction still follow the phone.
        Configuration only = new Configuration();
        only.fontScale = 0;
        only.uiMode = look == DARK ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        applyOverrideConfiguration(only);
    }
}
