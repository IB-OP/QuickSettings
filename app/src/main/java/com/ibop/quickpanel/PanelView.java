package com.ibop.quickpanel;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shows what Rust draws and passes touches to it. */
final class PanelView extends View {
    interface Host { void close(); void power(); void screenshot(); void notifications(); }

    private final Host host;
    private final Controls controls;
    /** 0 is hidden above the screen, 1 is fully down. */
    private float progress = 1;
    private android.animation.ValueAnimator animator;
    private long engine;
    private Bitmap bitmap;
    private ByteBuffer buffer;
    private long lastFrame;
    private boolean dragging;

    private final Runnable longPress = () -> {
        if (engine == 0) return;
        int a = Native.longPress(engine);
        if (a >= 30 && a < 42) {
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (PanelView.this.controls.longPress(a - 30)) closeSoon();
        }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() { refresh(false); postDelayed(this, 700); }
    };

    PanelView(Context context, Host host) {
        super(context);
        this.host = host;
        controls = new Controls(context);
        byte[] font = readFont();
        engine = font == null ? 0 : Native.create(font);
        setContentDescription("Quick panel");
    }

    private static byte[] readFont() {
        for (String path : new String[]{"/system/fonts/Roboto-Regular.ttf", "/system/fonts/RobotoStatic-Regular.ttf", "/system/fonts/DroidSans.ttf"}) {
            File f = new File(path);
            if (!f.canRead()) continue;
            try (InputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] chunk = new byte[65536];
                for (int n; (n = in.read(chunk)) > 0; ) out.write(chunk, 0, n);
                return out.toByteArray();
            } catch (Exception ignored) { }
        }
        return null;
    }

    private void refresh(boolean snap) {
        if (engine == 0) return;
        MediaController m = controls.media();
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        // 0 means no choice: follow the wallpaper (Android 12+) or the built-in lilac
        int accent = getContext().getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("accent", 0);
        if (accent == 0 && Build.VERSION.SDK_INT >= 31) {
            accent = getContext().getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        }
        float level = dragging ? Native.brightness(engine) : controls.brightness();
        Native.state(engine, controls.mask(), level, Controls.playing(m), dark, accent, snap);
        Date now = new Date();
        Native.text(engine, 0, android.text.format.DateFormat.getTimeFormat(getContext()).format(now));
        Native.text(engine, 1, new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now));
        Native.text(engine, 2, controls.battery());
        Native.text(engine, 3, controls.internet());
        Native.text(engine, 4, Controls.meta(m, MediaMetadata.METADATA_KEY_TITLE));
        Native.text(engine, 5, Controls.meta(m, MediaMetadata.METADATA_KEY_ARTIST));
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refresh(true);
        postDelayed(poll, 700);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(poll);
        removeCallbacks(longPress);
        controls.release();
        if (engine != 0) { Native.destroy(engine); engine = 0; }
        super.onDetachedFromWindow();
    }

    /** Pixels per dp of the 390-wide design; short (landscape) screens get a narrower sheet. */
    private float scale() {
        android.util.DisplayMetrics d = getResources().getDisplayMetrics();
        int w = getWidth() > 0 ? getWidth() : d.widthPixels;
        int h = getHeight() > 0 ? getHeight() : d.heightPixels;
        return Math.min(w / 390f, h / 620f);
    }

    int sheetHeight() { return engine == 0 ? 1 : Math.round(Native.height(engine) * scale()); }

    private float left() { return (getWidth() - Math.round(390 * scale())) / 2f; }

    void setProgress(float value) {
        progress = Math.max(0, Math.min(1, value));
        invalidate();
    }

    /** Slides to open (1) or closed (0), then runs `done`. */
    void slideTo(float target, Runnable done) {
        if (animator != null) { animator.removeAllListeners(); animator.cancel(); }
        animator = android.animation.ValueAnimator.ofFloat(progress, target);
        animator.setDuration(220);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        animator.addUpdateListener(a -> setProgress((float) a.getAnimatedValue()));
        if (done != null) {
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { post(done); }
            });
        }
        animator.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (engine == 0 || getWidth() == 0 || getHeight() == 0) return;
        int w = Math.round(390 * scale()), h = sheetHeight();
        if (bitmap == null || bitmap.getWidth() != w || bitmap.getHeight() != h) {
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            buffer = ByteBuffer.allocateDirect(w * h * 4);
        }
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        boolean moving = Native.render(engine, buffer, w, h, dt);
        buffer.rewind();
        bitmap.copyPixelsFromBuffer(buffer);
        // a light dim below the sheet, so the app behind stays visible
        canvas.drawColor(Color.argb(Math.round(90 * progress), 0, 0, 0));
        canvas.drawBitmap(bitmap, left(), -(1 - progress) * h, null);
        if (moving) postInvalidateOnAnimation();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (engine == 0) { host.close(); return true; }
        float s = scale();
        float x = (e.getX() - left()) / s, y = e.getY() / s;
        int kind;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: kind = 0; postDelayed(longPress, 450); break;
            case MotionEvent.ACTION_MOVE: kind = 1; break;
            case MotionEvent.ACTION_UP: kind = 2; removeCallbacks(longPress); break;
            default: kind = 3; removeCallbacks(longPress); break;
        }
        int action = Native.touch(engine, kind, x, y);
        if (action == 1) {
            dragging = true;
            removeCallbacks(longPress);
            if (controls.setBrightness(Native.brightness(engine))) closeSoon();
        } else if (action >= 10 && action < 22) {
            performClick();
            int tile = action - 10;
            if (tile == 9) host.screenshot();
            else if (controls.tap(tile)) closeSoon();
            else postDelayed(() -> refresh(false), 250);
        } else if (action >= 50 && action <= 52) {
            MediaController m = controls.media();
            if (m == null) {
                controls.say("Play something first, and allow notification access");
            } else if (action == 50) {
                if (Controls.playing(m)) m.getTransportControls().pause(); else m.getTransportControls().play();
            } else if (action == 51) {
                m.getTransportControls().skipToPrevious();
            } else {
                m.getTransportControls().skipToNext();
            }
            postDelayed(() -> refresh(false), 250);
        } else if (action == 60) {
            controls.open(android.provider.Settings.ACTION_SETTINGS);
            closeSoon();
        } else if (action == 61) {
            post(host::power);
        } else if (action == 62) {
            getContext().startActivity(new android.content.Intent(getContext(), MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            closeSoon();
        } else if (action == 63) {
            post(host::notifications);
        } else if (action == 99) {
            closeSoon();
        }
        if (kind >= 2) dragging = false;
        invalidate();
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    /** Removing a view inside its own touch event is unsafe, so post it. */
    private void closeSoon() { post(host::close); }
}
