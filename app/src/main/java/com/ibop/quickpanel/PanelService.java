package com.ibop.quickpanel;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

/** Keeps an invisible swipe strip at the top right and opens the panel from it. */
public class PanelService extends AccessibilityService implements PanelView.Host {
    private WindowManager windows;
    private View trigger;
    private PanelView panel;

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class);
        addTrigger();
    }

    private WindowManager.LayoutParams params(int w, int h, int extraFlags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | extraFlags,
            PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private void addTrigger() {
        float d = getResources().getDisplayMetrics().density;
        trigger = new View(this);
        final float[] startY = new float[1];
        trigger.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) startY[0] = e.getRawY();
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getRawY() - startY[0] > 24 * d) show();
            return true;
        });
        WindowManager.LayoutParams p = params((int) (130 * d), (int) (32 * d), 0);
        p.gravity = Gravity.TOP | Gravity.END;
        windows.addView(trigger, p);
    }

    private void show() {
        if (panel != null) return;
        boolean blur = Build.VERSION.SDK_INT >= 31 && windows.isCrossWindowBlurEnabled();
        panel = new PanelView(this, this, blur);
        WindowManager.LayoutParams p = params(-1, -1, blur ? WindowManager.LayoutParams.FLAG_BLUR_BEHIND : 0);
        if (blur) p.setBlurBehindRadius(90);
        windows.addView(panel, p);
        panel.setTranslationY(-80);
        panel.setAlpha(0);
        panel.animate().translationY(0).alpha(1).setDuration(220).start();
    }

    @Override public void close() {
        if (panel != null) { windows.removeView(panel); panel = null; }
    }

    @Override public void power() { close(); performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }

    @Override public void screenshot() {
        View v = panel;
        if (v == null || Build.VERSION.SDK_INT < 28) return;
        v.post(() -> { close(); trigger.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), 400); });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        close();
        if (trigger != null) { windows.removeView(trigger); trigger = null; }
        super.onDestroy();
    }
}
