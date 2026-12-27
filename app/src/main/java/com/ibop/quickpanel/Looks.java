package com.ibop.quickpanel;

import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;

final class Looks {
    /** The whole display, bars included. */
    @SuppressWarnings("deprecation")
    static DisplayMetrics screen(Context c) {
        DisplayMetrics d = new DisplayMetrics();
        c.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(d);
        return d;
    }

    /** "theme": 0 follows the phone, 1 light, 2 dark. */
    static boolean dark(Context c) {
        int theme = c.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("theme", 0);
        if (theme != 0) return theme == 2;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
}
