package com.ibop.quickpanel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

/** Turns the various ways Android hands out pictures into small bitmaps. */
final class Images {
    static Bitmap from(Context c, Object value, int max) {
        try {
            if (value instanceof Bitmap) return shrink((Bitmap) value, max);
            if (value instanceof Icon) value = ((Icon) value).loadDrawable(c);
            if (value instanceof BitmapDrawable) return shrink(((BitmapDrawable) value).getBitmap(), max);
            if (value instanceof Drawable) {
                Bitmap out = Bitmap.createBitmap(max, max, Bitmap.Config.ARGB_8888);
                ((Drawable) value).setBounds(0, 0, max, max);
                ((Drawable) value).draw(new Canvas(out));
                return out;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static Bitmap shrink(Bitmap b, int max) {
        if (b == null) return null;
        int longest = Math.max(b.getWidth(), b.getHeight());
        if (longest <= max) return b;
        if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
        return Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * max / longest), Math.max(1, b.getHeight() * max / longest), true);
    }
}
