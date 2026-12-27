package com.ibop.quickpanel;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;

/** The phone's home screen wallpaper, cut to the screen. */
final class Wallpaper {
    /** Null if Android will not hand it over, which it only does with storage access. */
    @android.annotation.SuppressLint("MissingPermission")
    static Bitmap get(Context c) {
        try {
            Drawable d = WallpaperManager.getInstance(c).getDrawable();
            if (d == null || d.getIntrinsicWidth() <= 0) return null;
            DisplayMetrics screen = LockScreen.screen(c);
            int w = screen.widthPixels / 2, h = screen.heightPixels / 2;
            float scale = Math.max(w / (float) d.getIntrinsicWidth(), h / (float) d.getIntrinsicHeight());
            int dw = Math.round(d.getIntrinsicWidth() * scale), dh = Math.round(d.getIntrinsicHeight() * scale);
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
            d.draw(new Canvas(out));
            return out;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }
}
