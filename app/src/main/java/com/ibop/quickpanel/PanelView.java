package com.ibop.quickpanel;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.SystemClock;
import android.view.DisplayCutout;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Paints what the engine lays out and passes touches to it. */
final class PanelView extends View implements Painter.Source {
    interface Host {
        void close(); void power(); void screenshot(); void lock();
        /** Close because another screen has been opened. */
        default void opened() { close(); }
        /** The window behind the sheet is blurred. */
        default boolean blurred() { return false; }
        /** Let touches through to whatever is underneath. */
        default void passTouches(View view, boolean through) { }
    }

    /** Everything read from Android in one go, off the main thread. */
    private static final class Snapshot {
        int mask, kind;
        float[] levels = new float[6];
        float progress;
        boolean dark, playing, media, detailOn, muted;
        int accent;
        final String[] text = new String[11];
        Bitmap art;
        List<Row> notes, found;
    }

    private final Host host;
    private final Controls controls;
    private final Painter painter = new Painter();
    private final String[] fixed = Native.strings();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Snapshot now = new Snapshot();
    private List<Row> notes = new ArrayList<>();
    private List<Row> found = new ArrayList<>();
    /** Swiped away, but Android has not caught up yet. */
    private final Map<String, Long> hidden = new HashMap<>();
    /** 0 is hidden above the screen, 1 is fully down. */
    private float progress = 1;
    private ValueAnimator animator;
    private long engine;
    private long lastFrame;
    private boolean dragging, loading, again, started;
    private int ticks;
    /** 0 everything, 1 notifications only, 2 controls only. */
    private final int view;
    private boolean full;
    private boolean covering;
    /** What was on screen before the system panel was opened underneath. */
    private Bitmap still;
    private final Paint backing = new Paint();

    private final Runnable longPress = () -> {
        if (engine == 0) return;
        int a = Native.longPress(engine);
        if (a >= 200 && a < 220) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (PanelView.this.controls.longPress(a - 200)) closeSoon();
        }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            // ask for a fresh Wi-Fi scan now and then while the list is open
            if (engine != 0 && kind() == 1 && ++ticks % 15 == 0) controls.scanWifi();
            refresh();
            postDelayed(this, 1000);
        }
    };

    PanelView(Context context, Host host, int view) {
        super(context);
        this.view = view;
        // "mode": 0 sheet, 1 full screen, 2 split into notifications and controls
        full = context.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("mode", 0) > 0;
        this.host = host;
        controls = new Controls(context);
        engine = Native.create();
        sendMode();
        setContentDescription("Quick panel");
    }

    private int kind() { return engine == 0 ? 0 : (int) Native.get(engine, 7); }

    private Snapshot read(int kind) {
        Context c = getContext();
        Snapshot s = new Snapshot();
        s.kind = kind;
        s.dark = Looks.dark(c);
        // 0 means no choice: follow the wallpaper (Android 12+) or the built-in lilac
        s.accent = c.getSharedPreferences("panel", Context.MODE_PRIVATE).getInt("accent", 0);
        if (s.accent == 0 && Build.VERSION.SDK_INT >= 31) {
            s.accent = c.getColor(s.dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        }
        s.mask = controls.mask();
        s.levels = controls.levels();
        s.muted = controls.ringMuted();
        s.detailOn = kind == 1 ? controls.wifiOn() : controls.bluetoothOn();
        Date date = new Date();
        s.text[0] = android.text.format.DateFormat.getTimeFormat(c).format(date);
        s.text[1] = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(date);
        s.text[2] = controls.battery();
        s.text[3] = controls.internet();
        s.text[4] = controls.wifiName();
        s.text[5] = kind == 2 ? "Bluetooth" : "Wi-Fi";
        readMedia(s);
        s.text[9] = "Playing " + (s.text[8].isEmpty() ? "media" : s.text[8]) + " on";
        s.text[10] = controls.output();
        return s;
    }

    private void readMedia(Snapshot s) {
        MediaController m = controls.media();
        s.text[6] = Controls.meta(m, MediaMetadata.METADATA_KEY_TITLE);
        s.text[7] = Controls.meta(m, MediaMetadata.METADATA_KEY_ARTIST);
        s.text[8] = "";
        s.playing = Controls.playing(m);
        s.media = m != null && (s.playing || !s.text[6].isEmpty());
        if (m == null) return;
        try {
            s.text[8] = getContext().getPackageManager()
                .getApplicationLabel(getContext().getPackageManager().getApplicationInfo(m.getPackageName(), 0)).toString();
        } catch (Exception ignored) { }
        MediaMetadata d = m.getMetadata();
        PlaybackState p = m.getPlaybackState();
        if (d == null) return;
        Bitmap art = d.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = d.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = d.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        s.art = Images.from(getContext(), art, 480);
        long length = d.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (p != null && length > 0) {
            long at = p.getPosition();
            if (s.playing) at += (long) ((SystemClock.elapsedRealtime() - p.getLastPositionUpdateTime()) * p.getPlaybackSpeed());
            s.progress = at / (float) length;
        }
    }

    /** Reads Android in the background, so no frame is ever held up. */
    private void refresh() {
        // while covered the switches keep what was just asked for, and are read again afterwards
        if (engine == 0 || covering) return;
        if (loading) { again = true; return; }
        loading = true;
        int kind = kind();
        worker.execute(() -> {
            Snapshot s = null;
            try {
                s = read(kind);
                if (MediaListener.connected()) s.notes = MediaListener.rows();
                if (kind != 0) s.found = kind == 1 ? controls.wifiRows() : controls.bluetoothRows();
            } catch (Throwable e) {
                android.util.Log.w("QuickPanel", "refresh failed", e);
            }
            Snapshot done = s;
            post(() -> {
                loading = false;
                if (done != null && engine != 0 && !covering) apply(done);
                if (again) { again = false; refresh(); }
            });
        });
    }

    private void apply(Snapshot s) {
        now = s;
        push(false);
        if (s.notes == null) {
            notes = new ArrayList<>();
            Row ask = new Row("access");
            ask.app = "Quick Panel";
            ask.title = "Show notifications here";
            ask.text = "Tap, then allow notification access";
            ask.tap = () -> controls.open(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            notes.add(ask);
        } else {
            long expired = SystemClock.uptimeMillis() - 4000;
            hidden.values().removeIf(when -> when < expired);
            notes = s.notes;
            notes.removeIf(row -> hidden.containsKey(row.key));
        }
        Native.rows(engine, 0, Row.ids(notes), Row.flags(notes));
        if (s.kind != 0 && s.kind == kind()) {
            Native.detail(engine, s.kind, s.detailOn);
            found = s.found == null ? new ArrayList<>() : s.found;
            Native.rows(engine, 1, Row.ids(found), Row.flags(found));
        }
        invalidate();
    }

    /**
     * Keeps the screen looking as it did while a tile is pressed in the system panel underneath.
     * `picture` is what was on screen, or null on phones too old to give us one.
     */
    void cover(boolean on, Bitmap picture) {
        covering = on;
        still = picture;
        host.passTouches(this, on);
        invalidate();
    }

    /** Reads the switches again, after something outside the panel changed one. */
    void sync() { refresh(); }

    private void sendMode() {
        int height = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels;
        // the split screens already show one thing each, so only the combined view goes side by side
        Native.mode(engine, full, view, height / scale(), wide());
    }

    void setFull(boolean value) {
        if (engine == 0 || value == full) return;
        full = value;
        sendMode();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (engine != 0 && started) { sendMode(); invalidate(); }
    }

    private void push(boolean snap) {
        // the engine may have been pulled out to full screen by a touch
        if (started) full |= Native.isFull(engine);
        sendMode();
        Snapshot s = now;
        float[] levels = s.levels.clone();
        if (dragging) for (int i = 0; i < levels.length; i++) levels[i] = Native.get(engine, i);
        String status = s.text[3];
        int flags = (s.playing ? 1 : 0) | (s.media ? 2 : 0) | (s.dark ? 4 : 0)
            | ("No internet".equals(status) || "Not connected".equals(status) ? 8 : 0)
            | (s.text[4] == null || s.text[4].isEmpty() ? 0 : 16)
            | (s.muted ? 32 : 0) | (host.blurred() ? 64 : 0);
        // leave a slice of the app behind visible, however many notifications there are
        float maxHeight = getResources().getDisplayMetrics().heightPixels * 0.92f / scale();
        Native.state(engine, s.mask, levels, s.progress, flags, s.accent, maxHeight, snap);
    }

    private void openList(int kind) {
        found = new ArrayList<>();
        Native.detail(engine, kind, kind == 1 ? controls.wifiOn() : controls.bluetoothOn());
        now.text[5] = kind == 2 ? "Bluetooth" : "Wi-Fi";
        if (kind == 1) controls.scanWifi();
        refresh();
    }

    @Override public String text(int source) {
        if (source < 1000) return fixed[source];
        if (source < 2000) return now.text[source - 1000];
        int k = source - 2000;
        List<Row> rows = k < 1000 ? notes : found;
        int i = k % 1000 / 16, field = k % 1000 % 16;
        if (i >= rows.size()) return "";
        Row row = rows.get(i);
        if (field == 0) return row.app;
        if (field == 1) return row.time;
        if (field == 2) return row.title;
        if (field == 3) return row.text;
        return field - 4 < row.buttonNames.length ? row.buttonNames[field - 4] : "";
    }

    @Override public Bitmap image(int source) {
        if (source == 0) return now.art;
        int k = source - 10, i = k / 4;
        if (i >= notes.size()) return null;
        Row row = notes.get(i);
        return k % 4 == 0 ? row.icon : k % 4 == 1 ? row.large : row.picture;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // the switches must be right in the very first frame; lists follow a moment later
        now = read(0);
        push(true);
        Native.opened(engine);
        started = true;
        MediaListener.changed = this::refresh;
        refresh();
        postDelayed(poll, 1000);
    }

    @Override protected void onDetachedFromWindow() {
        MediaListener.changed = null;
        removeCallbacks(poll);
        removeCallbacks(longPress);
        controls.release();
        worker.shutdown();
        if (engine != 0) { Native.destroy(engine); engine = 0; }
        super.onDetachedFromWindow();
    }

    private int screenWidth() { return getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels; }
    private int screenHeight() { return getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels; }

    private boolean wide() { return view == 0 && screenWidth() > screenHeight(); }

    /** Width of the design: two 390 columns side by side in landscape. */
    private int units() { return wide() ? 780 : 390; }

    /** Room to leave at both sides for a camera hole or notch. */
    private int margin() {
        if (Build.VERSION.SDK_INT < 28 || getRootWindowInsets() == null) return 0;
        DisplayCutout cutout = getRootWindowInsets().getDisplayCutout();
        return cutout == null ? 0 : Math.max(cutout.getSafeInsetLeft(), cutout.getSafeInsetRight());
    }

    /**
     * Pixels per dp of the design. Upright it fits the width. On its side it stays at a comfortable
     * touch size and scrolls, instead of shrinking to fit the little height there is.
     */
    private float scale() {
        int w = screenWidth(), h = screenHeight();
        float density = getResources().getDisplayMetrics().density;
        if (w <= h) return Math.min(w / 390f, h / 700f);
        return Math.min((w - 2 * margin()) / (float) units(), density * 1.15f);
    }

    int sheetHeight() {
        if (engine == 0) return 1;
        float height = Native.get(engine, 6);
        // before the first frame the strip still needs a distance to measure the pull against
        return Math.round((height > 0 ? height : 600) * scale());
    }

    private float left() { return (getWidth() - units() * scale()) / 2f; }

    void setProgress(float value) {
        progress = Math.max(0, Math.min(1, value));
        invalidate();
    }

    /** Slides to open (1) or closed (0), then runs `done`. */
    void slideTo(float target, Runnable done) {
        if (animator != null) { animator.removeAllListeners(); animator.cancel(); }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(target > 0 ? 380 : 260);
        animator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        animator.addUpdateListener(a -> setProgress((float) a.getAnimatedValue()));
        if (done != null) {
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { post(done); }
            });
        }
        animator.start();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (engine == 0 || !started) return;
        long time = System.nanoTime();
        // after a rest the first step is one ordinary frame, not the whole gap
        float dt = lastFrame == 0 || time - lastFrame > 100_000_000L ? 1 / 60f : (time - lastFrame) / 1e9f;
        lastFrame = time;
        int[] commands = Native.frame(engine, dt);
        float s = scale();
        float height = Native.get(engine, 6) * s;
        // a light dim below the sheet, so the app behind stays visible
        if (covering) {
            // nothing of the system panel may show, and nothing should seem to change
            int colour = Native.backing(engine);
            if (still != null) {
                int[] at = new int[2];
                getLocationOnScreen(at);
                canvas.drawBitmap(still, -at[0], -at[1], null);
                backing.setColor(colour);
                backing.setAlpha(255);
                // the same rounded bottom the sheet has, until it reaches the end of the screen
                float corner = height < getHeight() - 1 ? 32 * s : 0;
                canvas.drawRoundRect(left(), -corner, left() + units() * s, height, corner, corner, backing);
            } else {
                canvas.drawColor(colour);
            }
        } else {
            canvas.drawColor(Color.argb(Math.round(90 * progress), 0, 0, 0));
        }
        if (wide() && left() > 0.5f && !covering) {
            // carry the sheet's colour into the margins beside it
            backing.setColor(Native.backing(engine));
            backing.setAlpha(Math.round((host.blurred() ? 217 : 247) * progress));
            canvas.drawRect(0, 0, left(), height, backing);
            canvas.drawRect(getWidth() - left(), 0, getWidth(), height, backing);
        }
        canvas.save();
        canvas.translate(left(), -(1 - progress) * height);
        canvas.scale(s, s);
        painter.draw(canvas, commands, this);
        canvas.restore();
        handleEvents();
        if (commands[0] != 0) postInvalidateOnAnimation();
    }

    /** Things to do once a card has finished leaving the screen. */
    private void handleEvents() {
        List<Row> gone = new ArrayList<>();
        boolean clear = false;
        for (int e; (e = Native.event(engine)) != 0; ) {
            if (e == 63) clear = true;
            else if (e >= 2000 && e - 2000 < notes.size()) gone.add(notes.get(e - 2000));
        }
        if (!gone.isEmpty()) {
            for (Row row : gone) {
                if (row.dismiss != null) row.dismiss.run();
                hidden.put(row.key, SystemClock.uptimeMillis());
            }
            notes = new ArrayList<>(notes);
            notes.removeAll(gone);
            Native.rows(engine, 0, Row.ids(notes), Row.flags(notes));
        }
        if (clear) { MediaListener.clearAll(); later(); }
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
        int action = Native.touch(engine, kind, x, y, e.getEventTime());
        if (action == 81) full = true;
        if (action != 0 && (action < 10 || action >= 16) && action != 99) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (action != 0) handle(action);
        // an upward swipe carries the sheet with it
        float pull = Native.get(engine, 8) * s;
        if (kind == 1 && (pull > 0 || progress < 1)) {
            if (animator != null) { animator.removeAllListeners(); animator.cancel(); }
            setProgress(1 - pull / Math.max(1, sheetHeight()));
        } else if (kind >= 2 && action != 99 && progress < 1) {
            slideTo(1, null);
        }
        if (kind >= 2) {
            if (dragging) later();
            dragging = false;
        }
        invalidate();
        return true;
    }

    private void handle(int action) {
        if (action >= 10 && action < 16) {
            int slider = action - 10;
            dragging = true;
            removeCallbacks(longPress);
            now.levels[slider] = Native.get(engine, slider);
            if (slider == 0 ? controls.setBrightness(now.levels[0]) : controls.setVolume(slider, now.levels[slider])) closeSoon();
        } else if (action >= 100 && action < 120) {
            performClick();
            int tile = action - 100;
            if (tile == 9) host.screenshot();
            else if (tile == 18) post(host::lock);
            else if (controls.tap(tile)) closeSoon();
            else {
                // show the change at once; the next reading corrects it if Android refused
                if (tile != 15) now.mask ^= 1 << tile;
                push(false);
                later();
            }
        } else if (action >= 4000) {
            int i = (action - 4000) / 4, k = (action - 4000) % 4;
            if (i < notes.size() && k < notes.get(i).buttons.length) {
                if (notes.get(i).buttons[k].run()) closeSoon(); else later();
            }
        } else if (action >= 1000 && action < 2000) {
            List<Row> rows = kind() != 0 ? found : notes;
            int i = action - 1000;
            if (i < rows.size() && rows.get(i).tap != null) {
                if (rows.get(i).tap.run()) closeSoon(); else later();
            }
        } else if (action >= 50 && action <= 52) {
            MediaController m = controls.media();
            if (m != null) {
                if (action == 50) {
                    if (Controls.playing(m)) m.getTransportControls().pause(); else m.getTransportControls().play();
                    now.playing = !now.playing;
                    push(false);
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
            getContext().startActivity(new Intent(getContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            closeSoon();
        } else if (action == 70 || action == 71) {
            openList(action - 69);
        } else if (action == 72) {
            if (controls.tap(kind() - 1)) closeSoon(); else later();
        } else if (action == 73) {
            controls.longPress(kind() - 1);
            closeSoon();
        } else if (action == 74) {
            Native.detail(engine, 0, false);
            refresh();
        } else if (action == 98) {
            post(host::close);
        } else if (action == 99) {
            post(host::close);
        }
    }

    /** Give Android a moment to apply a change before reading it back. */
    private void later() { postDelayed(this::refresh, 500); }

    @Override public boolean performClick() { super.performClick(); return true; }

    /** Removing a view inside its own touch event is unsafe, so post it. */
    private void closeSoon() { post(host::opened); }
}
