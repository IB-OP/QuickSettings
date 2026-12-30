package com.ibop.quickpanel;

import android.graphics.Bitmap;

/** One card in the notification, Wi-Fi or Bluetooth list. */
final class Row {
    /** Returns true if another screen was opened and the panel should close. */
    interface Tap { boolean run(); }

    final String key;
    String app = "", time = "", title = "", text = "";
    boolean simple, highlight;
    Bitmap icon, large, picture;
    String[] buttonNames = new String[0];
    Tap[] buttons = new Tap[0];
    /** Percent, or -1 for none. */
    int progress = -1;
    /** Lines the text needs when the card is opened out. */
    int lines = 1;
    Tap tap;
    Runnable dismiss;
    /** A call or alarm popup standing in for Android's: it stays up while it rings. */
    boolean ringing;

    Row(String key) { this.key = key; }

    /** A two-line entry for the Wi-Fi and Bluetooth lists. */
    static Row simple(String title, String sub, boolean highlight, Tap tap) {
        Row r = new Row(title);
        r.simple = true;
        r.title = title;
        r.text = sub;
        r.highlight = highlight;
        r.tap = tap;
        return r;
    }

    /** The bits the engine needs; matches the F_ constants in core/src/lib.rs. */
    int flags() {
        int f = 0;
        if (highlight) f |= 1;
        if (dismiss != null) f |= 2;
        if (simple) return f | 4;
        if (picture != null) f |= 8;
        if (large != null) f |= 16;
        f |= Math.min(3, buttonNames.length) << 5;
        f |= Math.max(1, Math.min(12, lines)) << 8;
        if (progress >= 0) f |= 1 << 16 | Math.min(100, progress) << 17;
        return f;
    }

    static int[] ids(java.util.List<Row> rows) {
        int[] out = new int[rows.size()];
        for (int i = 0; i < out.length; i++) out[i] = rows.get(i).key.hashCode();
        return out;
    }

    static int[] flags(java.util.List<Row> rows) {
        int[] out = new int[rows.size()];
        for (int i = 0; i < out.length; i++) out[i] = rows.get(i).flags();
        return out;
    }
}
