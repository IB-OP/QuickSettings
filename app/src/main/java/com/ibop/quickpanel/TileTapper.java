package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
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
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean busy;

    TileTapper(AccessibilityService service) { this.service = service; }

    boolean busy() { return busy; }

    void cancel() { handler.removeCallbacksAndMessages(null); busy = false; }

    /** `uncover` removes whatever hides the screen; `done` runs once the shade is closed again. */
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
                AccessibilityNodeInfo tile = find(root, labels, 0);
                if (tile != null) {
                    click(tile);
                    handler.postDelayed(() -> finish(done), 130);
                    return;
                }
            }
            // some phones do not report windows that are covered: show the screen and keep looking
            if (now - started > 700) uncover.run();
            // give the shade time to arrive, then try the following pages
            if (now - started > 900 && now - scrolled > 350 && page < 4) {
                for (AccessibilityNodeInfo root : roots) {
                    if (scroll(root, 0)) {
                        look(labels, uncover, done, notFound, started, page + 1, now);
                        return;
                    }
                }
            }
            if (now - started > 2800) {
                finish(done);
                handler.postDelayed(notFound, 250);
                return;
            }
            look(labels, uncover, done, notFound, started, page, scrolled);
        }, 45);
    }

    private void finish(Runnable done) {
        service.performGlobalAction(Build.VERSION.SDK_INT >= 31
            ? AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
            : AccessibilityService.GLOBAL_ACTION_BACK);
        handler.postDelayed(() -> { busy = false; done.run(); }, 260);
    }

    private List<AccessibilityNodeInfo> systemRoots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        for (AccessibilityWindowInfo window : service.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null) continue;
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

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String[] labels, int depth) {
        if (node == null || depth > 40) return null;
        if (node.isVisibleToUser() && (matches(node.getContentDescription(), labels) || matches(node.getText(), labels))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i), labels, depth + 1);
            if (found != null) return found;
        }
        return null;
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
