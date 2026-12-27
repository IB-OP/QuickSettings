package com.ibop.quickpanel;

import android.content.Context;
import android.graphics.*;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Our keypad over the phone's. Each key is passed straight on to the real one, which does the
 * checking; nothing typed is kept here, only how many dots to draw.
 */
final class PinView extends View {
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "delete", "0", "enter"};
    private final LockScreen owner;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Painter painter = new Painter();
    private final Bitmap wallpaper;
    private final int accent;
    private final RectF box = new RectF();
    private int dots, pressed = -1;
    private long wrongAt;
    private final long since = System.currentTimeMillis();

    PinView(Context context, LockScreen owner) {
        super(context);
        this.owner = owner;
        wallpaper = Wallpaper.get(context);
        int chosen = context.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("accent", 0);
        if (chosen == 0) chosen = android.os.Build.VERSION.SDK_INT >= 31 ? context.getColor(android.R.color.system_accent1_200) : 0xffcfbdfe;
        accent = chosen | 0xff000000;
        setContentDescription("PIN pad");
    }

    private float unit() { return Math.min(getWidth() / 390f, getHeight() / 780f); }

    private void place(int i) {
        float u = unit();
        float cx = getWidth() / 2f + (i % 3 - 1) * 104 * u;
        float cy = getHeight() - (4 - i / 3) * 90 * u - 20 * u;
        box.set(cx - 40 * u, cy - 38 * u, cx + 40 * u, cy + 38 * u);
    }

    @Override protected void onDraw(Canvas canvas) {
        float u = unit();
        float in = Math.min(1, (System.currentTimeMillis() - since) / 260f);
        paint.setShader(null);
        paint.setColor(0xff121016);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        if (wallpaper != null) {
            paint.setAlpha(255);
            canvas.drawBitmap(wallpaper, null, new RectF(0, 0, getWidth(), getHeight()), paint);
            canvas.drawColor(0xb3000000);
        }
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        long wrong = System.currentTimeMillis() - wrongAt;
        paint.setColor(Color.WHITE);
        paint.setTextSize(20 * u);
        canvas.drawText(wrong < 1500 ? "Wrong PIN" : "Enter your PIN", getWidth() / 2f, getHeight() * 0.18f, paint);
        float shake = wrong < 400 ? (float) Math.sin(wrong / 25.0) * 14 * u : 0;
        paint.setColor(accent);
        for (int i = 0; i < dots; i++) {
            canvas.drawCircle(getWidth() / 2f + (i - (dots - 1) / 2f) * 24 * u + shake, getHeight() * 0.26f, 7 * u, paint);
        }
        canvas.save();
        canvas.translate(0, (1 - in) * 120 * u);
        for (int i = 0; i < KEYS.length; i++) {
            place(i);
            boolean on = i == pressed;
            paint.setColor(KEYS[i].equals("enter") ? accent : on ? (accent & 0x00ffffff) | 0x99000000 : 0x33ffffff);
            float radius = on ? 18 * u : 38 * u;
            canvas.drawRoundRect(box, radius, radius, paint);
            paint.setColor(KEYS[i].equals("enter") ? 0xff1f1a26 : Color.WHITE);
            if (KEYS[i].equals("delete")) {
                painter.icon(canvas, 49, box.centerX() - 13 * u, box.centerY() - 13 * u, 26 * u, Color.WHITE);
            } else if (KEYS[i].equals("enter")) {
                painter.icon(canvas, 23, box.centerX() - 14 * u, box.centerY() - 14 * u, 28 * u, 0xff1f1a26);
            } else {
                paint.setTextSize(30 * u);
                canvas.drawText(KEYS[i], box.centerX(), box.centerY() + 11 * u, paint);
            }
        }
        canvas.restore();
        if (in < 1 || wrong < 400) postInvalidateOnAnimation();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            for (int i = 0; i < KEYS.length; i++) {
                place(i);
                if (!box.contains(e.getX(), e.getY())) continue;
                pressed = i;
                press(KEYS[i]);
            }
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            pressed = -1;
        }
        invalidate();
        return true;
    }

    private void press(String key) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (!owner.press(key)) {
            // some phones unlock as soon as the PIN is complete and have no enter key
            if (!key.equals("enter")) owner.hide();
            else check();
            return;
        }
        if (key.equals("delete")) dots = Math.max(0, dots - 1);
        else if (key.equals("enter")) check();
        else dots = Math.min(16, dots + 1);
    }

    private void check() {
        postDelayed(() -> {
            if (!owner.stillLocked()) return;
            wrongAt = System.currentTimeMillis();
            dots = 0;
            invalidate();
        }, 900);
    }
}
