package com.ibop.quickpanel;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** An unseen patch over the system's recents button, so that pressing it opens ours. */
final class NavCover extends View {
    private final Runnable open;

    NavCover(Context context, Runnable open) {
        super(context);
        this.open = open;
        setContentDescription("Recent apps button");
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            setBackgroundColor(0x33ffffff);
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            setBackgroundColor(0);
            performClick();
        } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            setBackgroundColor(0);
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        open.run();
        return true;
    }
}
