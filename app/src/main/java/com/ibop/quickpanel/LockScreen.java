package com.ibop.quickpanel;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import java.util.ArrayList;
import java.util.List;

/**
 * Lays a Pixel-style lock screen over the system one. The system one stays in charge of
 * security: unlocking here only gets ours out of the way.
 */
final class LockScreen implements LockView.Owner {
    interface Actions {
        /** Opens the quick panel above the lock screen. */
        void lockPanel();
        /** Brings up the system's PIN pad. */
        void askUnlock();
        /** Whether the system's pad has this key: a digit, "enter" or "delete". */
        boolean hasKey(String key);
        boolean pressKey(String key);
    }

    private final Context context;
    private final Actions actions;
    private final WindowManager windows;
    private final KeyguardManager keyguard;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<View> added = new ArrayList<>();
    private LockView view;
    private PinView pin;
    private long shownAt;
    /** Tried out from the app, on a phone that is not locked. */
    private boolean trying;

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (view == null && pin == null) return;
            boolean awake = context.getSystemService(PowerManager.class).isInteractive();
            // unlocked, or a call has come in: get out of the way at once
            if (awake && ((!trying && !keyguard.isKeyguardLocked()) || inCall())) { hide(); return; }
            if (awake && view != null) view.setUnlocked(keyguard.isDeviceSecure() && !keyguard.isDeviceLocked());
            handler.postDelayed(this, awake ? 150 : 1000);
        }
    };

    LockScreen(Context context, Actions actions) {
        this.context = context;
        this.actions = actions;
        windows = context.getSystemService(WindowManager.class);
        keyguard = context.getSystemService(KeyguardManager.class);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("panel", Context.MODE_PRIVATE); }

    static boolean enabled(Context c) { return prefs(c).getBoolean("lockscreen", true); }

    static boolean hasFingerprint(Context c) { return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT); }

    /** Only when the person says so: phones claim face support they do not have set up. */
    static boolean hasFace(Context c) { return prefs(c).getBoolean("face_on", false); }

    static DisplayMetrics screen(Context c) {
        DisplayMetrics d = new DisplayMetrics();
        c.getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(d);
        return d;
    }

    /** Centre and radius of an under-screen fingerprint reader in pixels, or null. */
    static float[] sensor(Context c) {
        int choice = prefs(c).getInt("fp", 0);
        DisplayMetrics d = screen(c);
        if (choice == 2 || d.widthPixels > d.heightPixels) return null;
        float radius = 34 * d.density;
        if (choice == 1) {
            return new float[]{prefs(c).getFloat("fp_x", 0.5f) * d.widthPixels, prefs(c).getFloat("fp_y", 0.8f) * d.heightPixels, radius};
        }
        if (!hasFingerprint(c)) return null;
        // phones with a reader under the screen describe it here
        try {
            Resources system = Resources.getSystem();
            int id = system.getIdentifier("config_udfps_sensor_props", "array", "android");
            if (id != 0) {
                int[] at = system.getIntArray(id);
                if (at.length >= 3 && at[2] > 0) return new float[]{at[0], at[1], Math.max(at[2], radius * 0.7f)};
            }
        } catch (Resources.NotFoundException ignored) { }
        return null;
    }

    private boolean inCall() {
        return context.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL;
    }

    boolean showing() { return view != null || pin != null; }

    /** True once it has been up long enough for other windows to mean something. */
    boolean settled() { return view != null && System.currentTimeMillis() - shownAt > 800; }

    void show() {
        if (enabled(context)) lay(false);
    }

    void preview() { lay(true); }

    private void lay(boolean preview) {
        hide();
        if (inCall()) return;
        trying = preview;
        DisplayMetrics d = screen(context);
        float[] sensor = sensor(context);
        view = new LockView(context, this, sensor);
        shownAt = System.currentTimeMillis();
        if (sensor == null) {
            add(view, 0, 0, d.widthPixels, d.heightPixels, 0);
        } else {
            // the picture lets every touch through; unseen windows around the reader catch the rest
            add(view, 0, 0, d.widthPixels, d.heightPixels, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            int r = Math.round(sensor[2] * 1.25f), x = Math.round(sensor[0]), y = Math.round(sensor[1]);
            catcher(0, 0, d.widthPixels, y - r);
            catcher(0, y + r, d.widthPixels, d.heightPixels - y - r);
            catcher(0, y - r, x - r, 2 * r);
            catcher(x + r, y - r, d.widthPixels - x - r, 2 * r);
        }
        handler.post(watch);
    }

    private void catcher(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        View v = new View(context);
        LockView target = view;
        v.setOnTouchListener((x1, e) -> target.onTouchEvent(e));
        add(v, x, y, w, h, 0);
    }

    private void add(View v, int x, int y, int w, int h, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, x, y,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED | flags,
            PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        windows.addView(v, p);
        added.add(v);
    }

    /** The screen has just come on. */
    void wake() {
        if (!keyguard.isKeyguardLocked()) hide();
        else if (trying) show();
        else if (view == null) show();
        else if (pin != null) show();
        else {
            shownAt = System.currentTimeMillis();
            view.wake();
            handler.removeCallbacks(watch);
            handler.post(watch);
        }
    }

    void hide() {
        handler.removeCallbacks(watch);
        for (View v : added) windows.removeView(v);
        added.clear();
        view = null;
        pin = null;
    }

    @Override public void unlock() {
        boolean real = !trying;
        hide();
        if (!real) return;
        boolean ours = keyguard.isDeviceSecure() && keyguard.isDeviceLocked() && prefs(context).getBoolean("our_pin", true);
        if (!ours) { actions.askUnlock(); return; }
        // cover the screen first, letting touches through so the swipe reaches the lock underneath
        DisplayMetrics d = screen(context);
        PinView pad = pin = new PinView(context, this);
        shownAt = System.currentTimeMillis();
        // a sliver stays uncovered, or Android stops reporting the keys underneath
        add(pad, 0, 0, d.widthPixels - 2, d.heightPixels, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        actions.askUnlock();
        handler.postDelayed(() -> {
            if (pin != pad) return;
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) pad.getLayoutParams();
            p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            windows.updateViewLayout(pad, p);
            // a pattern or password, or keys we cannot find: hand over to the phone's own
            if (!actions.hasKey("1")) hide();
        }, 700);
        handler.post(watch);
    }

    boolean press(String key) { return actions.pressKey(key); }

    boolean stillLocked() { return keyguard.isDeviceLocked(); }

    @Override public void panel() { actions.lockPanel(); }

    @Override public void camera() {
        Intent i = new Intent("android.media.action.STILL_IMAGE_CAMERA_SECURE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        hide();
        try { context.startActivity(i); } catch (Exception e) { actions.askUnlock(); }
    }
}
