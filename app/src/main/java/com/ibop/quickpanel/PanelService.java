package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

/** Keeps an invisible strip over the status bar and pulls the panel down from it. */
public class PanelService extends AccessibilityService implements PanelView.Host, PopupView.Owner {
    private WindowManager windows;
    private View trigger;
    private PanelView panel;
    private PopupView popup;
    private TileTapper tapper;
    private boolean blurred, covering;
    private static PanelService running;
    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Taps a tile in the system quick settings. False if the service is off. */
    static boolean tapSystemTile(String[] labels, Runnable notFound) {
        PanelService s = running;
        if (s == null) return false;
        s.handler.post(() -> s.tapBehindCover(labels, notFound));
        return true;
    }

    static void popup(Row row) {
        PanelService s = running;
        if (s != null) s.handler.post(() -> s.showPopup(row));
    }

    static void popupGone(String key) {
        PanelService s = running;
        if (s != null) s.handler.post(() -> { if (s.popup != null && s.popup.row.key.equals(key)) s.popup.leave(); });
    }

    static boolean on() { return running != null; }

    private void showPopup(Row row) {
        android.content.SharedPreferences prefs = getSharedPreferences("panel", MODE_PRIVATE);
        if (!prefs.getBoolean("popups", true) || windows == null) return;
        // never over the lock screen, and not while the panel already lists it
        if (panel != null || getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !getSystemService(android.os.PowerManager.class).isInteractive()) return;
        removePopup();
        boolean attached = prefs.getInt("popup_style", 0) == 0;
        popup = new PopupView(this, row, this, attached, statusBarHeight());
        WindowManager.LayoutParams p = params(attached ? -1 : popup.startWidth(), popup.startHeight());
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = attached ? 0 : statusBarHeight();
        windows.addView(popup, p);
    }

    private void removePopup() {
        if (popup != null) { windows.removeView(popup); popup = null; }
    }

    @Override public void popupResize(PopupView view, int height) {
        if (view != popup) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) view.getLayoutParams();
        p.height = height;
        windows.updateViewLayout(view, p);
    }

    @Override public void popupDone(PopupView view) {
        if (view == popup) removePopup();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener settings = (prefs, key) -> {
        if ("right_only".equals(key) || "mode".equals(key)) resetTrigger();
    };

    private void tapBehindCover(String[] labels, Runnable notFound) {
        if (covering || tapper.busy()) return;
        covering = true;
        PanelView cover = panel;
        picture(picture -> {
            if (cover != null && cover == panel) cover.cover(true, picture);
            tapper.tap(labels,
                () -> { if (cover != null && cover == panel) cover.setAlpha(0); },
                () -> {
                    covering = false;
                    if (cover != null && cover == panel) {
                        cover.setAlpha(1);
                        cover.cover(false, null);
                        cover.sync();
                    }
                },
                () -> { removePanel(); notFound.run(); });
        });
    }

    private interface Picture { void ready(Bitmap picture); }

    /** The screen as it is now, to stand in front of the system panel. Null before Android 11. */
    private void picture(Picture then) {
        if (Build.VERSION.SDK_INT < 30 || panel == null) { then.ready(null); return; }
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult result) {
                try (android.hardware.HardwareBuffer buffer = result.getHardwareBuffer()) {
                    then.ready(Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace()));
                }
            }
            @Override public void onFailure(int code) { then.ready(null); }
        });
    }

    /** While covering, touches pass through, which also lets us see the system panel underneath. */
    @Override public void passTouches(View view, boolean through) {
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) view.getLayoutParams();
        if (p == null || view != panel) return;
        p.flags = through ? p.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : p.flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.updateViewLayout(view, p);
    }

    @Override public boolean blurred() { return blurred; }

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        tapper = new TileTapper(this);
        running = this;
        addTrigger();
        getSharedPreferences("panel", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settings);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { removePanel(); removePopup(); }
    };

    private WindowManager.LayoutParams params(int w, int h) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        float d = getResources().getDisplayMetrics().density;
        return id > 0 ? getResources().getDimensionPixelSize(id) : (int) (32 * d);
    }

    private int mode() { return getSharedPreferences("panel", MODE_PRIVATE).getInt("mode", 0); }

    /** The strip over the status bar that takes the place of the system pull-down. */
    private void addTrigger() {
        float d = getResources().getDisplayMetrics().density;
        trigger = new View(this);
        final float[] startY = new float[1], startX = new float[1], travel = new float[1];
        final boolean fullByDefault = mode() > 0;
        final boolean[] pulling = new boolean[1];
        trigger.setOnTouchListener((v, e) -> {
            float dy = e.getRawY() - startY[0];
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startY[0] = e.getRawY();
                    startX[0] = e.getRawX();
                    pulling[0] = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!pulling[0] && dy > 8 * d) {
                        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
                        // on the lock screen the system's own shade is used if ours is switched off there
                        if (locked && !getSharedPreferences("panel", MODE_PRIVATE).getBoolean("lock_panel", true)) {
                            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
                            return true;
                        }
                        pulling[0] = true;
                        // nothing private above a locked phone: controls only
                        show(locked ? 2 : viewFor(startX[0]));
                        travel[0] = panel.sheetHeight();
                    }
                    if (pulling[0] && panel != null) {
                        panel.setProgress(dy / travel[0]);
                        // keep pulling past the end of the sheet and it takes the whole screen
                        if (!fullByDefault) panel.setFull(dy > travel[0] + 60 * d);
                    }
                    break;
                default:
                    if (pulling[0] && panel != null) {
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && dy > 60 * d) panel.slideTo(1, null);
                        else close();
                    }
                    pulling[0] = false;
            }
            return true;
        });
        // split needs both halves of the edge
        boolean rightOnly = mode() != 2 && getSharedPreferences("panel", MODE_PRIVATE).getBoolean("right_only", false);
        WindowManager.LayoutParams p = params(rightOnly ? getResources().getDisplayMetrics().widthPixels / 2 : -1, statusBarHeight());
        p.gravity = Gravity.TOP | Gravity.END;
        windows.addView(trigger, p);
    }

    /** Re-adds the strip after its settings or the screen orientation change. */
    private void resetTrigger() {
        if (trigger != null) windows.removeView(trigger);
        addTrigger();
    }

    /** Split screens: which half of the top edge the finger started on. */
    private int viewFor(float x) {
        if (mode() != 2) return 0;
        boolean left = x < getResources().getDisplayMetrics().widthPixels / 2f;
        boolean notificationsLeft = getSharedPreferences("panel", MODE_PRIVATE).getBoolean("notifications_left", true);
        return left == notificationsLeft ? 1 : 2;
    }

    private void show(int view) {
        removePanel();
        removePopup();
        panel = new PanelView(this, this, view);
        panel.setProgress(0);
        WindowManager.LayoutParams p = params(-1, -1);
        blurred = false;
        if (Build.VERSION.SDK_INT >= 31 && windows.isCrossWindowBlurEnabled()) {
            p.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            p.setBlurBehindRadius((int) (24 * getResources().getDisplayMetrics().density));
            blurred = true;
        }
        windows.addView(panel, p);
    }

    private void removePanel() {
        if (panel != null) { windows.removeView(panel); panel = null; }
    }

    @Override public void close() {
        // nothing of the system's should be left behind ours
        if (tapper != null && !tapper.busy()) tapper.collapse();
        PanelView closing = panel;
        if (closing != null) closing.slideTo(0, () -> { if (panel == closing) removePanel(); });
    }

    /** A settings screen was opened from the panel. Behind a lock, it needs the PIN first. */
    @Override public void opened() {
        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
        close();
        if (locked) handler.postDelayed(this::askUnlock, 350);
    }

    /** The same swipe up the system lock screen waits for. */
    private void askUnlock() {
        android.util.DisplayMetrics d = Looks.screen(this);
        android.graphics.Path swipe = new android.graphics.Path();
        swipe.moveTo(d.widthPixels / 2f, d.heightPixels * 0.85f);
        swipe.lineTo(d.widthPixels / 2f, d.heightPixels * 0.2f);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(swipe, 0, 180)).build(), null, null);
    }

    @Override public void lock() {
        removePanel();
        if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        // an open panel stays and lays itself out again, so rotating or going dark does not shut it
        // a popup is sized for the old orientation
        removePopup();
        if (trigger != null) resetTrigger();
    }

    @Override public void power() { removePanel(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }

    @Override public void screenshot() {
        View v = panel;
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.post(() -> { removePanel(); handler.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 400); });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // the system panel turning up behind ours, outside a tap of our own
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || panel == null || covering || tapper.busy() || event.getPackageName() == null
                || !event.getPackageName().toString().contains("systemui")) return;
        String said = (event.getClassName() + " " + event.getText()).toLowerCase(java.util.Locale.ROOT);
        if (said.contains("shade") || said.contains("quick settings") || said.contains("statusbar") || said.contains("expanded")) {
            tapper.collapse();
        }
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        running = null;
        removePanel();
        removePopup();
        if (trigger != null) {
            getSharedPreferences("panel", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(settings);
            unregisterReceiver(screenOff);
            windows.removeView(trigger);
            trigger = null;
        }
        if (tapper != null) tapper.close();
        super.onDestroy();
    }
}
