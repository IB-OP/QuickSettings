package com.ibop.quickpanel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/** A new notification, attached to the top edge or floating under it. Swipe sideways to dismiss, up to hide, down to open out. */
final class PopupView extends View implements Painter.Source {
    interface Owner {
        void popupResize(PopupView view, int height);
        void popupDone(PopupView view);
    }

    final Row row;
    private final Owner owner;
    private final Painter painter = new Painter();
    private long engine;
    private long lastFrame;
    private int asked;
    private boolean leaving;
    private final Runnable timeout = this::leave;

    private final boolean attached;
    private final float inset;
    /** In the engine's units; an attached popup is as wide as its window. */
    private float width = 390;

    PopupView(Context context, Row row, Owner owner, boolean attached, int statusBar) {
        super(context);
        this.row = row;
        this.owner = owner;
        this.attached = attached;
        engine = Native.create();
        inset = statusBar / scale();
        Native.popup(engine, attached, inset, width);
        boolean dark = Looks.dark(context);
        int accent = context.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("accent", 0);
        if (accent == 0 && Build.VERSION.SDK_INT >= 31) {
            accent = context.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        }
        Native.state(engine, 0, new float[6], 0, dark ? 4 : 0, accent, 600, false);
        Native.rows(engine, 0, new int[]{row.key.hashCode()}, new int[]{row.flags()});
        setContentDescription(row.app + ": " + row.title);
    }

    private float scale() {
        android.util.DisplayMetrics d = getResources().getDisplayMetrics();
        // smaller in landscape, where a card at full size would cover half the screen
        return Math.min(d.widthPixels, d.heightPixels) / (d.widthPixels > d.heightPixels ? 520f : 390f);
    }

    int startHeight() { return Math.round((attached ? 220 : 110) * scale()); }
    int startWidth() { return Math.round(390 * scale()); }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        if (engine == 0 || !attached) return;
        width = Math.max(390, w / scale());
        Native.popup(engine, attached, inset, width);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setTranslationY(-startHeight());
        setAlpha(0);
        animate().translationY(0).alpha(1).setDuration(420).setInterpolator(new PathInterpolator(0.2f, attached ? 1f : 1.15f, 0.3f, 1f)).start();
        postDelayed(timeout, row.ringing ? 30000 : 5000);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(timeout);
        if (engine != 0) { Native.destroy(engine); engine = 0; }
        super.onDetachedFromWindow();
    }

    void leave() {
        if (leaving) return;
        leaving = true;
        animate().translationY(-getHeight()).alpha(0).setDuration(220).setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction(() -> owner.popupDone(this)).start();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (engine == 0) return;
        long time = System.nanoTime();
        float dt = lastFrame == 0 || time - lastFrame > 100_000_000L ? 1 / 60f : (time - lastFrame) / 1e9f;
        lastFrame = time;
        int[] commands = Native.frame(engine, dt);
        float s = scale();
        // the window is only as tall as the card, so the rest of the screen stays usable
        int height = Math.round((Native.get(engine, 6) + (attached ? 0 : 8)) * s);
        if (height != asked) {
            asked = height;
            post(() -> owner.popupResize(this, height));
        }
        canvas.save();
        canvas.translate((getWidth() - width * s) / 2, 0);
        canvas.scale(s, s);
        painter.draw(canvas, commands, this);
        canvas.restore();
        for (int e; (e = Native.event(engine)) != 0; ) {
            if (e >= 2000) {
                if (row.dismiss != null) row.dismiss.run();
                post(() -> owner.popupDone(this));
            }
        }
        if (commands[0] != 0) postInvalidateOnAnimation();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (engine == 0 || leaving) return false;
        float s = scale();
        int kind;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: kind = 0; removeCallbacks(timeout); break;
            case MotionEvent.ACTION_MOVE: kind = 1; break;
            case MotionEvent.ACTION_UP: kind = 2; break;
            default: kind = 3; break;
        }
        int action = Native.touch(engine, kind, (e.getX() - (getWidth() - width * s) / 2) / s, e.getY() / s, e.getEventTime());
        if (action == 99) {
            leave();
        } else if (action == 80) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        } else if (action >= 4000) {
            int k = (action - 4000) % 4;
            if (k < row.buttons.length) { row.buttons[k].run(); leave(); }
        } else if (action >= 1000 && action < 2000) {
            performClick();
            row.tap.run();
            leave();
        }
        // stays while being read, longer once opened out
        if (kind >= 2 && !leaving) postDelayed(timeout, row.ringing ? 30000 : Native.get(engine, 6) > 230 ? 10000 : 4000);
        invalidate();
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override public String text(int source) {
        if (source < 2000) return "";
        int field = (source - 2000) % 1000 % 16;
        if (field == 0) return row.app;
        if (field == 1) return row.time;
        if (field == 2) return row.title;
        if (field == 3) return row.text;
        return field - 4 < row.buttonNames.length ? row.buttonNames[field - 4] : "";
    }

    @Override public Bitmap image(int source) {
        int k = (source - 10) % 4;
        return source < 10 ? null : k == 0 ? row.icon : k == 1 ? row.large : row.picture;
    }
}
