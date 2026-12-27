package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

/** Keeps an invisible strip over the status bar and pulls the panel down from it. */
public class PanelService extends AccessibilityService implements PanelView.Host, PopupView.Owner, LockScreen.Actions {
    private WindowManager windows;
    private View trigger;
    private PanelView panel;
    private RecentsView recents;
    private LockScreen lockScreen;
    private SettingsMirror mirror;
    private View navCover, navProbe;
    private long replaced;
    private View handle;
    /** The app on screen, for its preview. */
    private String current = "";
    private final Runnable snap = () -> capture(current, null);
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
        if ("handle".equals(key)) addHandle();
        if ("mirror".equals(key) || "theme".equals(key) || "accent".equals(key)) mirror.hide();
        if ("nav_recents".equals(key)) addNavCover();
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                lockScreen.hide();
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                lockScreen.wake();
            } else {
                removePanel();
                removePopup();
                removeRecents();
                mirror.hide();
                // ready before the screen comes on again
                lockScreen.show();
            }
        }
    };

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        tapper = new TileTapper(this);
        lockScreen = new LockScreen(this, this);
        mirror = new SettingsMirror(this);
        running = this;
        addTrigger();
        addHandle();
        addNavCover();
        getSharedPreferences("panel", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settings);
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        screen.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenOff, screen);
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
                        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
                        // on the lock screen the system's own shade is used only if ours is switched off there
                        if (locked && !lockPanelOn()) {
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

    // ---- lock screen

    private boolean lockPanelOn() { return getSharedPreferences("panel", MODE_PRIVATE).getBoolean("lock_panel", true); }

    @Override public void lockPanel() {
        if (!lockPanelOn()) { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); return; }
        show(2);
        panel.slideTo(1, null);
    }

    @Override public void askUnlock() {
        // the same swipe up the system lock screen waits for
        handler.postDelayed(() -> {
            android.util.DisplayMetrics d = LockScreen.screen(this);
            android.graphics.Path swipe = new android.graphics.Path();
            swipe.moveTo(d.widthPixels / 2f, d.heightPixels * 0.85f);
            swipe.lineTo(d.widthPixels / 2f, d.heightPixels * 0.2f);
            dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(swipe, 0, 180)).build(), null, null);
        }, 80);
    }

    /** A settings screen was opened from the panel. Behind a lock, it needs the PIN first. */
    @Override public void opened() {
        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
        close();
        if (locked) { lockScreen.hide(); handler.postDelayed(this::askUnlock, 350); }
    }

    /** A key of the system's PIN pad, found by its name or its id. */
    private android.view.accessibility.AccessibilityNodeInfo key(String key) {
        for (android.view.accessibility.AccessibilityWindowInfo window : getWindows()) {
            android.view.accessibility.AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null) continue;
            String app = root.getPackageName().toString();
            if (!app.contains("systemui") && !app.contains("keyguard") && !app.startsWith("com.coloros.") && !app.startsWith("com.oplus.")) continue;
            android.view.accessibility.AccessibilityNodeInfo found = key(root, key, 0);
            if (found != null) return found;
        }
        return null;
    }

    private android.view.accessibility.AccessibilityNodeInfo key(android.view.accessibility.AccessibilityNodeInfo n, String key, int depth) {
        if (n == null || depth > 30) return null;
        String id = String.valueOf(n.getViewIdResourceName());
        String text = String.valueOf(n.getText()).trim(), said = String.valueOf(n.getContentDescription()).trim().toLowerCase(java.util.Locale.ROOT);
        boolean match = key.equals("enter") ? id.endsWith("key_enter") || said.equals("enter") || said.equals("ok") || said.equals("confirm")
            : key.equals("delete") ? id.endsWith("delete_button") || said.contains("delete") || said.contains("backspace")
            : id.endsWith(":id/key" + key) || text.equals(key) || said.equals(key) || said.startsWith(key + ",");
        if (match) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo found = key(n.getChild(i), key, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    @Override public boolean hasKey(String key) { return key(key) != null; }

    @Override public boolean pressKey(String key) {
        android.view.accessibility.AccessibilityNodeInfo node = key(key);
        for (int up = 0; node != null && up < 4; up++, node = node.getParent()) {
            if (node.isClickable() && node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    static void previewLock() {
        PanelService s = running;
        if (s != null) s.handler.post(s.lockScreen::preview);
    }

    // ---- recent apps

    private void addHandle() {
        if (handle != null) { windows.removeView(handle); handle = null; }
        // 0 off, 1 right, 2 left
        int side = getSharedPreferences("panel", MODE_PRIVATE).getInt("handle", 1);
        if (side == 0) return;
        float d = getResources().getDisplayMetrics().density;
        handle = new EdgeHandle(this, side == 1, this::recents);
        WindowManager.LayoutParams p = params((int) (16 * d), (int) (110 * d), 0);
        p.gravity = (side == 1 ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL;
        p.y = (int) (80 * d);
        windows.addView(handle, p);
    }

    private void removeNavCover() {
        if (navCover != null) { windows.removeView(navCover); navCover = null; }
        if (navProbe != null) { windows.removeView(navProbe); navProbe = null; }
    }

    private void addNavCover() {
        removeNavCover();
        // 0 off, 1 the button is on the left, 2 on the right
        int side = getSharedPreferences("panel", MODE_PRIVATE).getInt("nav_recents", 0);
        android.util.DisplayMetrics d = LockScreen.screen(this);
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        int height = id > 0 ? getResources().getDimensionPixelSize(id) : (int) (48 * d.density);
        if (side == 0 || d.widthPixels > d.heightPixels || height <= 0) return;
        navCover = new NavCover(this, this::recents);
        WindowManager.LayoutParams p = params((int) (d.widthPixels * 0.3f), height, 0);
        p.gravity = Gravity.BOTTOM | (side == 1 ? Gravity.LEFT : Gravity.RIGHT);
        windows.addView(navCover, p);
        // laid out like an ordinary app, to see when a video or game has hidden the buttons
        View probe = navProbe = new View(this);
        View cover = navCover;
        probe.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int[] at = new int[2];
            probe.getLocationOnScreen(at);
            boolean shown = at[1] + probe.getHeight() < LockScreen.screen(this).heightPixels - height / 2;
            cover.setVisibility(shown ? View.VISIBLE : View.GONE);
        });
        WindowManager.LayoutParams q = new WindowManager.LayoutParams(1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        q.gravity = Gravity.TOP | Gravity.START;
        windows.addView(probe, q);
    }

    /** Is this the phone's own recent apps screen? Phones name it differently. */
    private boolean systemRecents(AccessibilityEvent event, String app) {
        boolean system = app.contains("systemui") || app.contains("launcher") || app.contains("recents")
            || app.startsWith("com.coloros.") || app.startsWith("com.oplus.") || app.equals(Recents.launcher(this));
        if (!system) return false;
        String name = String.valueOf(event.getClassName()).toLowerCase(java.util.Locale.ROOT);
        if (name.contains("recents") || name.contains("overview")) return true;
        // where recents is part of the home screen, only what it announces gives it away
        for (CharSequence text : event.getText()) {
            String said = String.valueOf(text).toLowerCase(java.util.Locale.ROOT);
            if (said.equals("recent apps") || said.equals("overview") || said.equals("recent tasks") || said.equals("recents")) return true;
        }
        return false;
    }

    static void showRecents() {
        PanelService s = running;
        if (s != null) s.handler.post(s::recents);
    }

    @Override public void recents() {
        if (recents != null || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        boolean overPanel = panel != null;
        removePanel();
        removePopup();
        // a fresh picture of the app being left, taken before we cover it
        if (overPanel) handler.postDelayed(this::openRecents, 60);
        else capture(current, this::openRecents);
    }

    private void openRecents() {
        if (recents != null) return;
        mirror.hide();
        recents = new RecentsView(this, this::removeRecents);
        windows.addView(recents, params(-1, -1, 0));
    }

    private void removeRecents() {
        if (recents != null) { windows.removeView(recents); recents = null; }
    }

    /** Keeps a small picture of `app` in memory. `then` runs whether or not one could be taken. */
    private void capture(String app, Runnable then) {
        boolean wanted = !app.isEmpty() && panel == null && recents == null
            && getSharedPreferences("panel", MODE_PRIVATE).getBoolean("previews", true)
            && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (!wanted) { if (then != null) then.run(); return; }
        if (Build.VERSION.SDK_INT < 30) {
            Capture.grab(this, picture -> {
                if (picture != null && app.equals(current)) Recents.previews.put(app, picture);
                if (then != null) then.run();
            });
            return;
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult result) {
                try (android.hardware.HardwareBuffer buffer = result.getHardwareBuffer()) {
                    Bitmap full = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (full != null && app.equals(current)) {
                        Bitmap copy = full.copy(Bitmap.Config.ARGB_8888, false);
                        Recents.previews.put(app, Bitmap.createScaledBitmap(copy, copy.getWidth() / 2, copy.getHeight() / 2, true));
                    }
                }
                if (then != null) then.run();
            }
            @Override public void onFailure(int code) { if (then != null) then.run(); }
        });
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
        // nothing of the system's should be left behind ours
        if (tapper != null && !tapper.busy()) tapper.collapse();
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
        removeRecents();
        mirror.hide();
        resetTrigger();
        addHandle();
        addNavCover();
        if (lockScreen.showing()) lockScreen.show();
    }

    @Override public void power() { removePanel(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }

    @Override public void screenshot() {
        View v = panel;
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.post(() -> { removePanel(); trigger.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 400); });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getPackageName() == null) return;
        String app = event.getPackageName().toString();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // everything else is only of interest for the copy of Settings
            if (mirror != null && mirror.settings(app)) mirror.changed();
            return;
        }
        if (mirror != null && !app.equals("android")) {
            boolean activity = Recents.activity(this, app, event.getClassName());
            // the notification shade has to come out in front
            if (app.contains("systemui")) {
                String name = (event.getClassName() + " " + event.getText()).toLowerCase(java.util.Locale.ROOT);
                if (name.contains("shade") || name.contains("quick settings")) mirror.peek(true);
            } else {
                if (recents == null) mirror.screen(app, activity);
            }
        }
        // an alarm, call or camera opening above the lock screen must not be hidden by ours
        if (lockScreen != null && lockScreen.settled() && !app.equals(getPackageName()) && !app.equals(Recents.launcher(this))
                && (app.contains("incallui") || app.contains("dialer") || app.contains("clock") || app.contains("alarm") || app.contains("camera"))) {
            lockScreen.hide();
        }
        // the phone's own recents has come up: put ours over it and send it away
        if (getSharedPreferences("panel", MODE_PRIVATE).getBoolean("replace_recents", true) && systemRecents(event, app)) {
            long now = android.os.SystemClock.uptimeMillis();
            if (recents == null && now - replaced > 1500 && !getSystemService(KeyguardManager.class).isKeyguardLocked()) {
                replaced = now;
                handler.removeCallbacks(snap);
                removePanel();
                removePopup();
                openRecents();
                // Back, not Home: after Home, Android holds up app launches for a few seconds
                handler.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_BACK), 250);
            }
            return;
        }
        boolean screen = Recents.activity(this, app, event.getClassName());
        if (app.equals(Recents.launcher(this))) {
            current = "";
            handler.removeCallbacks(snap);
            return;
        }
        // the system panel turning up behind ours, outside a tap of our own
        if (panel != null && !tapper.busy() && app.contains("systemui")) {
            String said = (event.getClassName() + " " + event.getText()).toLowerCase(java.util.Locale.ROOT);
            if (said.contains("shade") || said.contains("quick settings") || said.contains("statusbar") || said.contains("expanded")) {
                tapper.collapse();
            }
        }
        // keyboards, dialogs and the shade are not apps one switches between. Coming back to an
        // app is not always reported as a screen of it, so one already listed counts too
        if (app.equals(getPackageName()) || getPackageManager().getLaunchIntentForPackage(app) == null
                || !(screen || Recents.listed(this, app)) || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        current = app;
        Recents.opened(this, app);
        // once it has had time to draw itself
        handler.removeCallbacks(snap);
        handler.postDelayed(snap, 1200);
    }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        running = null;
        if (tapper != null) tapper.cancel();
        handler.removeCallbacks(snap);
        removeNavCover();
        if (lockScreen != null) lockScreen.hide();
        if (mirror != null) mirror.hide();
        removeRecents();
        if (handle != null) { windows.removeView(handle); handle = null; }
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
