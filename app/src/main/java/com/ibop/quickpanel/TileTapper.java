package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * For switches Android does not let apps flip: opens the phone's own quick settings,
 * taps the matching tile and closes them again. Only looks at system UI windows.
 */
final class TileTapper {
    private final AccessibilityService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Reading another app's screen is slow, so none of it happens where the panel is drawn. */
    private final HandlerThread thread = new HandlerThread("tiles");
    private final Handler handler;
    private volatile boolean busy;

    TileTapper(AccessibilityService service) {
        this.service = service;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    boolean busy() { return busy; }

    void close() { handler.removeCallbacksAndMessages(null); thread.quitSafely(); busy = false; }

    /** `uncover` removes whatever hides the screen; `done` runs once the shade is closed again. All run on the main thread. */
    void tap(String[] labels, Runnable uncover, Runnable done, Runnable notFound) {
        if (busy) return;
        busy = true;
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);
        look(labels, uncover, done, notFound, SystemClock.uptimeMillis(), 0, 0);
    }

    /** Checks every few milliseconds, so the tile is pressed the moment it exists. */
    private void look(String[] labels, Runnable uncover, Runnable done, Runnable notFound, long started, int page, long scrolled) {
        handler.postDelayed(() -> {
            long now = SystemClock.uptimeMillis();
            List<AccessibilityNodeInfo> roots = systemRoots();
            for (AccessibilityNodeInfo root : roots) {
                AccessibilityNodeInfo tile = find(root, labels);
                if (tile != null) {
                    android.util.Log.i("QuickPanel", "pressing " + labels[0] + " after " + (now - started) + " ms");
                    click(tile);
                    handler.postDelayed(() -> finish(labels, done), 130);
                    return;
                }
            }
            // some phones do not report windows that are covered: show the screen and keep looking
            if (now - started > 1500) main.post(uncover);
            // give the shade time to arrive, then try the following pages
            if (now - started > 1300 && now - scrolled > 450 && page < 4) {
                for (AccessibilityNodeInfo root : roots) {
                    if (scroll(root, 0)) {
                        look(labels, uncover, done, notFound, started, page + 1, now);
                        return;
                    }
                }
            }
            if (now - started > 4000) {
                android.util.Log.w("QuickPanel", "no tile " + labels[0] + " among " + roots.size() + " system windows");
                finish(labels, done);
                main.postDelayed(notFound, 500);
                return;
            }
            look(labels, uncover, done, notFound, started, page, scrolled);
        }, 45);
    }

    private void finish(String[] labels, Runnable done) {
        collapse();
        confirm(labels, done, 0);
    }

    /**
     * Sends the system panel away. Phones differ in which of these they obey, so all of them are
     * used, as QuickSettings does. Each does nothing when no panel is open.
     */
    void collapse() {
        if (Build.VERSION.SDK_INT >= 31) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        }
        try {
            service.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
        } catch (Exception ignored) { }
        Object bar = service.getSystemService("statusbar");
        for (String name : new String[]{"collapsePanels", "collapse"}) {
            try {
                bar.getClass().getMethod(name).invoke(bar);
                return;
            } catch (Exception ignored) { }
        }
    }

    /** A tall system window is the panel, whatever it is showing: toggles or notifications. */
    private boolean shadeWindow() {
        android.util.DisplayMetrics screen = Looks.screen(service);
        Rect bounds = new Rect();
        for (AccessibilityWindowInfo window : service.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null || !root.getPackageName().toString().contains("systemui")) continue;
            window.getBoundsInScreen(bounds);
            CharSequence title = window.getTitle();
            boolean volume = title != null && title.toString().toLowerCase(Locale.ROOT).contains("volume");
            if (!volume && bounds.height() > screen.heightPixels / 2 && bounds.width() > screen.widthPixels / 2) return true;
        }
        return false;
    }

    private boolean tileShowing(String[] labels) {
        for (AccessibilityNodeInfo root : systemRoots()) {
            if (find(root, labels) != null) return true;
        }
        return false;
    }

    /** Looks again, and keeps closing for as long as the panel is still there. */
    private void confirm(String[] labels, Runnable done, int tries) {
        handler.postDelayed(() -> {
            boolean window = shadeWindow();
            if ((window || tileShowing(labels)) && tries < 6) {
                collapse();
                // Back as a last resort, for phones that ignore the rest. Not before the panel has had
                // time to slide away: a Back sent while it is leaving reaches the app behind
                if (window && tries >= 2) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                confirm(labels, done, tries + 1);
            } else {
                busy = false;
                main.post(done);
                // some phones finish opening late, after they were told to close
                handler.postDelayed(this::collapse, 350);
                handler.postDelayed(this::collapse, 1100);
            }
        }, tries == 0 ? 160 : 320);
    }

    private List<AccessibilityNodeInfo> systemRoots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        for (AccessibilityWindowInfo window : service.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null) continue;
            // the status bar has icons named like tiles, and is not the panel
            Rect bounds = new Rect();
            window.getBoundsInScreen(bounds);
            android.util.DisplayMetrics screen = Looks.screen(service);
            if (bounds.height() < screen.heightPixels / 4 || bounds.width() < screen.widthPixels / 3) continue;
            root.refresh();
            String name = root.getPackageName().toString();
            if (name.contains("systemui") || name.startsWith("com.oplus.") || name.startsWith("com.coloros.")) out.add(root);
        }
        return out;
    }

    private static boolean matches(CharSequence text, String[] labels) {
        if (text == null) return false;
        String value = text.toString().trim().toLowerCase(Locale.ROOT);
        for (String label : labels) {
            if (!value.startsWith(label)) continue;
            // "Wi-Fi, on" is the tile, "Wi-Fi calling" is not
            if (value.length() == label.length() || ",.:\n".indexOf(value.charAt(label.length())) >= 0) return true;
        }
        return false;
    }

    /**
     * The tile with one of these names. A tile's own description is trusted first: other tiles can
     * show the same words underneath (mobile data says "Airplane mode" while that is on).
     */
    private AccessibilityNodeInfo find(AccessibilityNodeInfo root, String[] labels) {
        AccessibilityNodeInfo named = search(root, labels, 0, false);
        return named != null ? named : search(root, labels, 0, true);
    }

    private AccessibilityNodeInfo search(AccessibilityNodeInfo node, String[] labels, int depth, boolean byText) {
        if (node == null || depth > 40) return null;
        if (depth < 3) node.refresh();
        if (node.isVisibleToUser()) {
            boolean found = byText ? matches(node.getText(), labels) && !belongsElsewhere(node, labels)
                : matches(node.getContentDescription(), labels);
            if (found) return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = search(node.getChild(i), labels, depth + 1, byText);
            if (found != null) return found;
        }
        return null;
    }

    /** Is this text part of a tile that calls itself something else? */
    private static boolean belongsElsewhere(AccessibilityNodeInfo node, String[] labels) {
        AccessibilityNodeInfo up = node.getParent();
        for (int i = 0; up != null && i < 4; i++, up = up.getParent()) {
            CharSequence name = up.getContentDescription();
            if (name != null && name.length() > 0) return !matches(name, labels);
        }
        return false;
    }

    private void click(AccessibilityNodeInfo tile) {
        AccessibilityNodeInfo node = tile;
        for (int up = 0; node != null && up < 4; up++, node = node.getParent()) {
            if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        }
        Rect r = new Rect();
        tile.getBoundsInScreen(r);
        Path path = new Path();
        path.moveTo(r.centerX(), r.centerY());
        service.dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null);
    }

    private boolean scroll(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 40) return false;
        // never scroll a slider: that would change brightness or volume
        boolean slider = node.getRangeInfo() != null || String.valueOf(node.getClassName()).contains("SeekBar");
        if (!slider && node.isVisibleToUser() && node.isScrollable()
                && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            if (scroll(node.getChild(i), depth + 1)) return true;
        }
        return false;
    }
}
