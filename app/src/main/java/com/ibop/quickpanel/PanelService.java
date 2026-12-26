package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

/** Keeps an invisible strip over the status bar and pulls the panel down from it. */
public class PanelService extends AccessibilityService implements PanelView.Host, PopupView.Owner {
    private WindowManager windows;
    private View trigger;
    private PanelView panel;
    private View watcher;
    private TileTapper tapper;
    private static PanelService running;

    /** Taps a tile in the system quick settings. False if the service is off. */
    static boolean tapSystemTile(String[] labels, Runnable notFound) {
        PanelService s = running;
        if (s == null) return false;
        s.handler.post(() -> s.tapBehindCover(labels, notFound));
        return true;
    }

    private PopupView popup;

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
        if (!getSharedPreferences("panel", MODE_PRIVATE).getBoolean("popups", true)) return;
        // never over the lock screen, and not while the panel already lists it
        if (panel != null || getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !getSystemService(android.os.PowerManager.class).isInteractive()) return;
        removePopup();
        boolean attached = attachedPopups();
        popup = new PopupView(this, row, this, attached, statusBarHeight());
        WindowManager.LayoutParams p = params(attached ? -1 : popup.startWidth(), popup.startHeight(), 0);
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

    private void tapBehindCover(String[] labels, Runnable notFound) {
        if (tapper.busy()) return;
        PanelView cover = panel;
        if (cover != null) cover.cover(true);
        Runnable uncover = () -> { if (cover != null && cover == panel) cover.setAlpha(0); };
        Runnable done = () -> { if (cover != null && cover == panel) { cover.setAlpha(1); cover.cover(false); } };
        tapper.tap(labels, uncover, done, () -> { removePanel(); notFound.run(); });
    }

    /** While covering, touches and taps pass through to the system panel underneath. */
    void passTouches(View view, boolean through) {
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) view.getLayoutParams();
        if (p == null || view != panel) return;
        p.flags = through ? p.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : p.flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.updateViewLayout(view, p);
    }

    // ---- popups

    private boolean attachedPopups() { return getSharedPreferences("panel", MODE_PRIVATE).getInt("popup_style", 0) == 0; }

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener settings = (prefs, key) -> {
        if ("right_only".equals(key) || "mode".equals(key) || "statusbar".equals(key) || "theme".equals(key)) resetTrigger();
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { removePanel(); removePopup(); }
    };

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        tapper = new TileTapper(this);
        running = this;
        addTrigger();
        getSharedPreferences("panel", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settings);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    private WindowManager.LayoutParams params(int w, int h, int extraFlags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | extraFlags,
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

    /** The strip over the status bar that takes the place of the system pull-down. */
    private void addTrigger() {
        float d = getResources().getDisplayMetrics().density;
        boolean bar = getSharedPreferences("panel", MODE_PRIVATE).getBoolean("statusbar", false);
        trigger = bar ? new StatusBarView(this) : new View(this);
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
                        // on the lock screen, leave the toggles to the system
                        if (getSystemService(KeyguardManager.class).isKeyguardLocked()) {
                            performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
                            return true;
                        }
                        pulling[0] = true;
                        show(viewFor(startX[0]));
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
        boolean rightOnly = !bar && mode() != 2 && getSharedPreferences("panel", MODE_PRIVATE).getBoolean("right_only", false);
        int width = rightOnly ? getResources().getDisplayMetrics().widthPixels / 2 : -1;
        WindowManager.LayoutParams p = params(width, statusBarHeight(), 0);
        p.gravity = Gravity.TOP | Gravity.END;
        windows.addView(trigger, p);
        if (bar) addWatcher((StatusBarView) trigger);
    }

    /**
     * An unseen, untouchable window that is laid out like an ordinary app. It tells us when a
     * video or game has hidden the status bar, so that ours gets out of the way too.
     */
    private void addWatcher(StatusBarView bar) {
        watcher = new View(this);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 30) {
            watcher.setOnApplyWindowInsetsListener((v, insets) -> {
                bar.setSystemBarHidden(!insets.isVisible(WindowInsets.Type.statusBars()));
                return insets;
            });
        } else {
            View probe = watcher;
            probe.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                int[] at = new int[2];
                probe.getLocationOnScreen(at);
                bar.setSystemBarHidden(at[1] == 0);
            });
        }
        windows.addView(watcher, p);
    }

    /** Re-adds the strip after its settings or the screen orientation change. */
    private void resetTrigger() {
        if (trigger != null) windows.removeView(trigger);
        if (watcher != null) { windows.removeView(watcher); watcher = null; }
        addTrigger();
    }

    private int mode() { return getSharedPreferences("panel", MODE_PRIVATE).getInt("mode", 0); }

    /** Split screens: which half of the top edge the finger started on. */
    private int viewFor(float x) {
        if (mode() != 2) return 0;
        boolean left = x < getResources().getDisplayMetrics().widthPixels / 2f;
        boolean notificationsLeft = getSharedPreferences("panel", MODE_PRIVATE).getBoolean("notifications_left", true);
        return left == notificationsLeft ? 1 : 2;
    }

    private void show(int view) {
        removePopup();
        if (panel != null) { removePanel(); }
        panel = new PanelView(this, this, view);
        panel.setProgress(0);
        windows.addView(panel, params(-1, -1, 0));
    }

    private void removePanel() {
        if (panel != null) { windows.removeView(panel); panel = null; }
    }

    @Override public void close() {
        PanelView closing = panel;
        if (closing != null) closing.slideTo(0, () -> { if (panel == closing) removePanel(); });
    }

    @Override public void lock() {
        removePanel();
        if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        removePanel();
        removePopup();
        resetTrigger();
    }

    @Override public void power() { removePanel(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }

    @Override public void screenshot() {
        View v = panel;
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.post(() -> { removePanel(); trigger.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 400); });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        running = null;
        if (tapper != null) tapper.cancel();
        removePopup();
        removePanel();
        if (trigger != null) {
            getSharedPreferences("panel", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(settings);
            unregisterReceiver(screenOff);
        }
        if (trigger != null) { windows.removeView(trigger); trigger = null; }
        if (watcher != null) { windows.removeView(watcher); watcher = null; }
        super.onDestroy();
    }
}
