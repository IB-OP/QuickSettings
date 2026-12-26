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
    interface Host { void close(); void power(); void screenshot(); void lock(); }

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
    private java.util.List<Row> notes = new java.util.ArrayList<>();
    private java.util.List<Row> found = new java.util.ArrayList<>();
    private String mediaTitle = "", mediaArtist = "";
    private final android.text.TextPaint paint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private int ticks;

    private final Runnable longPress = () -> {
        if (engine == 0) return;
        int a = Native.longPress(engine);
        if (a >= 200 && a < 220) {
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (PanelView.this.controls.longPress(a - 200)) closeSoon();
        }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() { // ask for a fresh Wi-Fi scan now and then while the list is open
            if (engine != 0 && (int) Native.get(engine, 3) == 1 && ++ticks % 15 == 0) controls.scanWifi();
            refresh(false); postDelayed(this, 1000); }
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
        float level = dragging ? Native.get(engine, 0) : controls.brightness();
        float volume = dragging ? Native.get(engine, 1) : controls.volume();
        int kind = (int) Native.get(engine, 3);
        mediaTitle = Controls.meta(m, MediaMetadata.METADATA_KEY_TITLE);
        mediaArtist = Controls.meta(m, MediaMetadata.METADATA_KEY_ARTIST);
        boolean media = m != null && (Controls.playing(m) || !mediaTitle.isEmpty());
        android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
        // leave a slice of the app behind visible, however many notifications there are
        float maxHeight = screen.heightPixels * 0.9f / scale();
        Native.state(engine, controls.mask(), level, volume, Controls.playing(m), media, dark, accent, maxHeight, snap);
        Date now = new Date();
        Native.text(engine, 0, android.text.format.DateFormat.getTimeFormat(getContext()).format(now));
        Native.text(engine, 1, new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now));
        Native.text(engine, 2, controls.battery());
        Native.text(engine, 3, controls.internet());
        Native.text(engine, 4, controls.wifiName());

        if (MediaListener.connected()) {
            notes = MediaListener.rows();
        } else {
            notes = new java.util.ArrayList<>();
            notes.add(new Row("Show notifications here", "Tap, then allow notification access", false, () -> {
                controls.open(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                return true;
            }, null));
        }
        Native.rows(engine, 0, notes.size(), 0);
        if (kind != 0) {
            boolean on = kind == 1 ? controls.wifiOn() : controls.bluetoothOn();
            Native.text(engine, 5, kind == 1 ? "Wi-Fi" : "Bluetooth");
            Native.detail(engine, kind, on);
            found = kind == 1 ? controls.wifiRows() : controls.bluetoothRows();
            long highlight = 0;
            for (int i = 0; i < Math.min(found.size(), 60); i++) if (found.get(i).highlight) highlight |= 1L << i;
            Native.rows(engine, 1, found.size(), highlight);
        }
        invalidate();
    }

    private void openList(int kind) {
        Native.detail(engine, kind, false);
        if (kind == 1) controls.scanWifi();
        refresh(false);
    }

    /** Row and media text is drawn here so every script and emoji renders properly. */
    private void drawText(Canvas canvas, float top) {
        float s = scale();
        int kind = (int) Native.get(engine, 3);
        int color = 0xff000000 | (int) Native.get(engine, 4);
        float[] l = Native.layout(engine);
        java.util.List<Row> rows = kind == 0 ? notes : found;
        canvas.save();
        canvas.translate(left(), top);
        canvas.scale(s, s);
        canvas.save();
        canvas.clipRect(0, l[0], 390, l[1]);
        for (int i = 2; i + 3 < l.length; i += 4) {
            int row = (int) l[i];
            if (row >= rows.size()) continue;
            // highlighted rows have a light background in both themes
            int c = l[i + 3] > 0 ? 0xff1f1a26 : color;
            line(canvas, rows.get(row).title, l[i + 1] + 18, l[i + 2] + 25, 14, c, true, 322);
            line(canvas, rows.get(row).sub, l[i + 1] + 18, l[i + 2] + 44, 12, c, false, 322);
        }
        canvas.restore();
        if (kind == 0 && l[0] > 560) {
            line(canvas, mediaTitle.isEmpty() ? "Now playing" : mediaTitle, 32, 540, 15, Color.WHITE, true, 180);
            line(canvas, mediaArtist, 32, 560, 12, Color.WHITE, false, 180);
        }
        canvas.restore();
    }

    private void line(Canvas canvas, String text, float x, float y, float size, int color, boolean bold, float room) {
        paint.setTextSize(size);
        paint.setColor(color);
        paint.setFakeBoldText(bold);
        String one = text.replace('\n', ' ');
        CharSequence cut = android.text.TextUtils.ellipsize(one, paint, room, android.text.TextUtils.TruncateAt.END);
        canvas.drawText(cut, 0, cut.length(), x, y, paint);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refresh(true);
        postDelayed(poll, 1000);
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
        return Math.min(w / 390f, h / 700f);
    }

    int sheetHeight() { return engine == 0 ? 1 : Math.round(Native.get(engine, 2) * scale()); }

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
        drawText(canvas, -(1 - progress) * h);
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
            if (controls.setBrightness(Native.get(engine, 0))) closeSoon();
        } else if (action == 2) {
            dragging = true;
            removeCallbacks(longPress);
            controls.setVolume(Native.get(engine, 1));
        } else if (action >= 100 && action < 120) {
            performClick();
            int tile = action - 100;
            if (tile == 9) host.screenshot();
            else if (tile == 18) post(host::lock);
            else if (controls.tap(tile)) closeSoon();
            else later();
        } else if (action >= 1000) {
            java.util.List<Row> rows = action < 2000 && (int) Native.get(engine, 3) != 0 ? found : notes;
            int i = action % 1000;
            if (i < rows.size()) {
                Row row = rows.get(i);
                if (action >= 2000) {
                    if (row.dismiss != null) row.dismiss.run();
                } else if (row.tap.run()) {
                    closeSoon();
                }
                later();
            }
        } else if (action >= 50 && action <= 52) {
            MediaController m = controls.media();
            if (m != null) {
                if (action == 50) {
                    if (Controls.playing(m)) m.getTransportControls().pause(); else m.getTransportControls().play();
                } else if (action == 51) {
                    m.getTransportControls().skipToPrevious();
                } else {
                    m.getTransportControls().skipToNext();
                }
                later();
            }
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
            MediaListener.clearAll();
            later();
        } else if (action == 70 || action == 71) {
            openList(action - 69);
        } else if (action == 72) {
            if (controls.tap((int) Native.get(engine, 3) - 1)) closeSoon(); else later();
        } else if (action == 73) {
            controls.longPress((int) Native.get(engine, 3) - 1);
            closeSoon();
        } else if (action == 74) {
            Native.detail(engine, 0, false);
            refresh(false);
        } else if (action == 99) {
            closeSoon();
        }
        if (kind >= 2) dragging = false;
        invalidate();
        return true;
    }

    /** Give Android a moment to apply a change before reading it back. */
    private void later() { postDelayed(() -> refresh(false), 300); }

    @Override public boolean performClick() { super.performClick(); return true; }

    /** Removing a view inside its own touch event is unsafe, so post it. */
    private void closeSoon() { post(host::close); }
}
