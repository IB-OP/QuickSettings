package com.ibop.quickpanel;

/** One line in the notification, Wi-Fi or Bluetooth list. */
final class Row {
    final String title, sub;
    final boolean highlight;
    /** Returns true if another screen was opened and the panel should close. */
    interface Tap { boolean run(); }
    final Tap tap;
    final Runnable dismiss;

    Row(String title, String sub, boolean highlight, Tap tap, Runnable dismiss) {
        this.title = title;
        this.sub = sub;
        this.highlight = highlight;
        this.tap = tap;
        this.dismiss = dismiss;
    }
}
