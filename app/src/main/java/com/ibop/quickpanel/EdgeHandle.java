package com.ibop.quickpanel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.Collections;

/** A small tab on the side of the screen: swipe it inwards for recent apps. */
final class EdgeHandle extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean right;
    private final Runnable open;
    private float downX, pulled;
    private boolean fired;

    EdgeHandle(Context context, boolean right, Runnable open) {
        super(context);
        this.right = right;
        this.open = open;
        setContentDescription("Recent apps handle");
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        // keep the system's back gesture from taking this small area
        if (Build.VERSION.SDK_INT >= 29) setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, r - l, b - t)));
    }

    @Override protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float w = 4 * d + Math.min(pulled, 8 * d);
        float x = right ? getWidth() - w - 2 * d : 2 * d;
        paint.setColor(0x99b8b0c4);
        canvas.drawRoundRect(x, getHeight() * 0.2f, x + w, getHeight() * 0.8f, w / 2, w / 2, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float d = getResources().getDisplayMetrics().density;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = e.getRawX();
            fired = false;
        }
        pulled = Math.max(0, right ? downX - e.getRawX() : e.getRawX() - downX);
        if (!fired && pulled > 24 * d) {
            fired = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            open.run();
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) pulled = 0;
        invalidate();
        return true;
    }
}
