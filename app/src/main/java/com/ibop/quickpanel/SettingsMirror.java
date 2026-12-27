package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A themed copy of whatever page of the phone's Settings is open, laid over it. The page is read
 * from the screen, so it is the phone's own list with its own switches, and a tap here is passed
 * on to the real row underneath.
 */
final class SettingsMirror implements SettingsView.Owner {
    /** One line of a settings page. */
    static final class Item {
        static final int PLAIN = 0, SWITCH = 1, SLIDER = 2, HEADER = 3;
        String title = "", summary = "";
        int type;
        boolean on, enabled = true;
        /** slider position, 0 to 1 */
        float value;

        String key() { return title + '\u0001' + (type == SLIDER ? "" : type == HEADER ? "h" : "r"); }
        String shown() { return title + summary + type + on + enabled + Math.round(value * 100); }
    }

    private static final class Found {
        final Item item = new Item();
        AccessibilityNodeInfo node, toggle;
    }

    private static final class Page {
        String title = "";
        final List<Found> rows = new ArrayList<>();
        AccessibilityNodeInfo scroller;
        boolean editing;
    }

    private final AccessibilityService service;
    private final WindowManager windows;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SettingsView view;
    private final Map<String, Item> items = new LinkedHashMap<>();
    private String title = "", home;
    /** scanning or looking for a row: content changes are our own doing */
    private boolean busy, original;
    private int generation;

    SettingsMirror(AccessibilityService service) {
        this.service = service;
        windows = service.getSystemService(WindowManager.class);
    }

    private boolean enabled() {
        return service.getSharedPreferences("panel", AccessibilityService.MODE_PRIVATE).getBoolean("mirror", true);
    }

    boolean settings(String app) {
        if (home == null) {
            ResolveInfo found = service.getPackageManager().resolveActivity(new Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_DEFAULT_ONLY);
            home = found == null || found.activityInfo == null ? "com.android.settings" : found.activityInfo.packageName;
        }
        // some makers keep parts of Settings in packages of their own
        return app.equals(home) || app.equals("com.android.settings") || (app.contains("settings")
            && (app.startsWith("com.coloros.") || app.startsWith("com.oppo.") || app.startsWith("com.oplus.")));
    }

    /** A screen changed somewhere on the phone. */
    void screen(String app, boolean activity) {
        if (settings(app)) {
            if (!enabled() || original) return;
            if (view == null) show();
            later(250);
        } else if (activity || app.equals(Recents.launcher(service))) {
            // left Settings: forget everything, including a wish to see the original
            original = false;
            hide();
        }
    }

    /** Something on the current page changed. */
    void changed() {
        if (view != null && !busy) later(200);
    }

    private final Runnable read = this::refresh;

    private void later(long delay) {
        handler.removeCallbacks(read);
        handler.postDelayed(read, delay);
    }

    private void show() {
        view = new SettingsView(service, this);
        android.util.DisplayMetrics d = LockScreen.screen(service);
        // a sliver is left uncovered, or Android stops reporting the page underneath
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(d.widthPixels - 2, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        windows.addView(view, p);
        items.clear();
        title = "";
    }

    void hide() {
        generation++;
        busy = false;
        handler.removeCallbacksAndMessages(null);
        if (view != null) { windows.removeView(view); view = null; }
        items.clear();
        title = "";
    }

    /** Out of sight while the notification shade or a dialog needs the screen. */
    void peek(boolean away) {
        if (view != null) view.setVisibility(away ? View.GONE : View.VISIBLE);
    }

    private AccessibilityNodeInfo root() {
        for (AccessibilityWindowInfo window : service.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null && root.getPackageName() != null && settings(root.getPackageName().toString())) return root;
        }
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        return root != null && root.getPackageName() != null && settings(root.getPackageName().toString()) ? root : null;
    }

    private void refresh() {
        if (view == null || busy) return;
        AccessibilityNodeInfo root = root();
        if (root == null) return;
        // dialogs and anything to type into are left to the real thing
        Rect bounds = new Rect();
        root.getBoundsInScreen(bounds);
        Page page = parse(root);
        boolean real = bounds.height() < LockScreen.screen(service).heightPixels * 0.7f || page.editing || page.rows.isEmpty();
        peek(real);
        if (real) return;
        boolean moved = !page.title.equals(title) || !overlaps(page);
        if (moved) {
            title = page.title;
            items.clear();
            merge(page);
            view.page(title, list(), true);
            scan();
        } else {
            merge(page);
            view.page(title, list(), false);
        }
    }

    private boolean overlaps(Page page) {
        for (Found f : page.rows) if (items.containsKey(f.item.key())) return true;
        return false;
    }

    private void merge(Page page) {
        for (Found f : page.rows) items.put(f.item.key(), f.item);
    }

    private List<Item> list() { return new ArrayList<>(items.values()); }

    // ---- the rest of a long page

    /** Scrolls the real page from end to end behind the copy, gathering rows, then goes back. */
    private void scan() {
        busy = true;
        step(++generation, true, 0);
    }

    private void step(int run, boolean forward, int count) {
        handler.postDelayed(() -> {
            if (run != generation || view == null) return;
            AccessibilityNodeInfo root = root();
            if (root == null) { busy = false; return; }
            Page page = parse(root);
            int before = items.size();
            merge(page);
            if (items.size() != before) view.page(title, list(), false);
            boolean moved = count < 14 && page.scroller != null && page.scroller.performAction(
                forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            if (moved) step(run, forward, count + 1);
            else if (forward) step(run, false, 0);
            else busy = false;
        }, 220);
    }

    // ---- passing taps on

    /** Finds the real row again, scrolling if it is off screen, and hands it over. */
    private void find(Item item, java.util.function.Consumer<Found> then) {
        busy = true;
        seek(++generation, item.key(), then, false, 0);
    }

    private void seek(int run, String key, java.util.function.Consumer<Found> then, boolean forward, int count) {
        if (run != generation || view == null) return;
        AccessibilityNodeInfo root = root();
        if (root == null) { busy = false; return; }
        Page page = parse(root);
        for (Found f : page.rows) {
            if (f.item.key().equals(key)) {
                busy = false;
                then.accept(f);
                later(450);
                return;
            }
        }
        // to the top first, then down
        boolean moved = count < 30 && page.scroller != null && page.scroller.performAction(
            forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        if (moved) handler.postDelayed(() -> seek(run, key, then, forward, count + 1), 180);
        else if (!forward) handler.postDelayed(() -> seek(run, key, then, true, 0), 180);
        else { busy = false; useOriginal(); }
    }

    @Override public void open(Item item) {
        find(item, f -> click(f.node));
    }

    @Override public void toggle(Item item) {
        find(item, f -> click(f.toggle != null ? f.toggle : f.node));
    }

    @Override public void slide(Item item, float value) {
        find(item, f -> {
            AccessibilityNodeInfo.RangeInfo range = f.node.getRangeInfo();
            if (range == null || android.os.Build.VERSION.SDK_INT < 24) return;
            Bundle to = new Bundle();
            to.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, range.getMin() + value * (range.getMax() - range.getMin()));
            f.node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), to);
        });
    }

    private void click(AccessibilityNodeInfo node) {
        for (int up = 0; node != null && up < 5; up++, node = node.getParent()) {
            if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        }
        useOriginal();
    }

    @Override public void back() {
        generation++;
        busy = false;
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        later(450);
    }

    /** Shows the phone's own page until Settings is left. */
    @Override public void useOriginal() {
        original = true;
        hide();
    }

    // ---- reading a page

    private static Page parse(AccessibilityNodeInfo root) {
        Page page = new Page();
        page.scroller = scroller(root, null, 0);
        walk(root, page, false, 0);
        return page;
    }

    private static int area(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return Math.max(0, r.width()) * Math.max(0, r.height());
    }

    /** The largest thing that scrolls up and down. */
    private static AccessibilityNodeInfo scroller(AccessibilityNodeInfo n, AccessibilityNodeInfo best, int depth) {
        if (n == null || depth > 30) return best;
        String kind = String.valueOf(n.getClassName());
        if (n.isScrollable() && !kind.contains("Pager") && !kind.contains("Horizontal") && (best == null || area(n) > area(best))) best = n;
        for (int i = 0; i < n.getChildCount(); i++) best = scroller(n.getChild(i), best, depth + 1);
        return best;
    }

    private static String text(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        return t == null ? "" : t.toString().trim();
    }

    private static final class Parts {
        final List<String> texts = new ArrayList<>();
        AccessibilityNodeInfo check, slider;
    }

    private static void gather(AccessibilityNodeInfo n, Parts p, int depth) {
        if (n == null || depth > 20) return;
        if (n.isCheckable() && p.check == null) p.check = n;
        if (n.getRangeInfo() != null && String.valueOf(n.getClassName()).contains("SeekBar")) p.slider = n;
        String t = text(n);
        // the words on a switch itself are only "on" and "off"
        if (!t.isEmpty() && !n.isCheckable()) p.texts.add(t);
        for (int i = 0; i < n.getChildCount(); i++) gather(n.getChild(i), p, depth + 1);
    }

    private static void walk(AccessibilityNodeInfo n, Page page, boolean inList, int depth) {
        if (n == null || depth > 30) return;
        String kind = String.valueOf(n.getClassName());
        if (kind.contains("EditText") && n.isFocused()) page.editing = true;
        if (n.isPassword()) page.editing = true;
        boolean list = inList || n.equals(page.scroller);
        boolean row = !n.equals(page.scroller) && (n.isClickable() || n.isCheckable() || (n.getRangeInfo() != null && kind.contains("SeekBar")));
        if (row) {
            Parts p = new Parts();
            gather(n, p, 0);
            boolean slider = p.slider != null;
            if (p.texts.isEmpty() && !slider) {
                // the back arrow and other bare icons of the title bar
                CharSequence label = n.getContentDescription();
                if (!list || label == null || label.length() == 0) return;
                p.texts.add(label.toString());
            }
            Found f = new Found();
            f.node = slider ? p.slider : n;
            f.toggle = p.check;
            Item item = f.item;
            item.title = p.texts.isEmpty() ? "Level" : p.texts.get(0);
            item.summary = p.texts.size() > 1 ? String.join(" \u00b7 ", p.texts.subList(1, p.texts.size())) : "";
            item.enabled = n.isEnabled();
            if (slider) {
                item.type = Item.SLIDER;
                AccessibilityNodeInfo.RangeInfo range = p.slider.getRangeInfo();
                float span = range.getMax() - range.getMin();
                item.value = span <= 0 ? 0 : (range.getCurrent() - range.getMin()) / span;
            } else if (p.check != null) {
                item.type = Item.SWITCH;
                item.on = p.check.isChecked();
            }
            page.rows.add(f);
            return;
        }
        String t = text(n);
        if (!t.isEmpty()) {
            if (list) {
                Found f = new Found();
                f.node = n;
                f.item.title = t;
                f.item.type = Item.HEADER;
                page.rows.add(f);
            } else if (page.title.isEmpty()) {
                page.title = t;
            }
        }
        // a collapsing toolbar keeps its title only as a description
        if (!list && page.title.isEmpty() && kind.contains("FrameLayout") && n.getContentDescription() != null && n.getChildCount() > 0) {
            page.title = n.getContentDescription().toString();
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), page, list, depth + 1);
    }
}
