package com.ibop.quickpanel;

import android.animation.ValueAnimator;
import android.app.AlarmManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.telephony.TelephonyManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Draws the lock screen and reads the swipes on it. */
final class LockView extends View {
    interface Owner { void unlock(); void panel(); void camera(); }

    /** Rounded digits on a 100 by 160 box. M move, L line, C curve, O oval, R rounded rectangle. */
    private static final String[] DIGITS = {
        "R 10 10 90 150 40",
        "M 25 40 L 58 10 L 58 150",
        "M 13 45 C 12 -1 88 -1 88 45 C 88 72 66 92 12 150 L 90 150",
        "M 16 30 C 32 -1 86 5 86 42 C 86 66 68 76 42 76 C 68 76 90 87 90 112 C 90 156 30 164 12 128",
        "M 70 150 L 70 10 L 10 110 L 92 110",
        "M 82 10 L 23 10 L 17 80 C 42 58 90 66 90 108 C 90 157 30 165 12 128",
        "M 72 10 C 36 38 12 76 12 108 C 12 164 90 164 90 108 C 90 60 30 56 14 92",
        "M 11 10 L 90 10 L 40 150",
        "O 18 10 82 76 O 12 76 88 150",
        "M 28 150 C 64 122 88 84 88 52 C 88 -4 10 -4 10 52 C 10 100 70 104 86 68",
    };

    private final Owner owner;
    private final float[] sensor;
    private final float d;
    private final SharedPreferences prefs;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Painter painter = new Painter();
    private final Path path = new Path();
    private final Bitmap photo;
    private final int tint;
    private final boolean face, fingerprint;
    private final RectF torchSpot = new RectF(), cameraSpot = new RectF(), playSpot = new RectF();
    private final List<RectF> cards = new ArrayList<>();
    private List<Row> notes = new ArrayList<>();
    private float drag, downX, downY;
    private long woke = System.currentTimeMillis();
    private boolean unlocked, torch, moved;
    private String torchCamera;
    private MediaController media;
    private final Controls controls;

    private final CameraManager.TorchCallback torchState = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) {
            if (id.equals(torchCamera)) { torch = on; invalidate(); }
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (getContext().getSystemService(PowerManager.class).isInteractive()) {
                notes = MediaListener.rows();
                media = controls.media();
                invalidate();
            }
            postDelayed(this, 1000);
        }
    };

    LockView(Context context, Owner owner, float[] sensor) {
        super(context);
        this.owner = owner;
        this.sensor = sensor;
        d = getResources().getDisplayMetrics().density;
        prefs = context.getSharedPreferences("panel", Context.MODE_PRIVATE);
        controls = new Controls(context);
        face = LockScreen.hasFace(context);
        fingerprint = LockScreen.hasFingerprint(context);
        int accent = prefs.getInt("accent", 0);
        if (accent == 0) accent = android.os.Build.VERSION.SDK_INT >= 31 ? context.getColor(android.R.color.system_accent1_200) : 0xffcfbdfe;
        // the clock is a pale wash of the accent
        tint = Color.rgb((Color.red(accent) + 2 * 255) / 3, (Color.green(accent) + 2 * 255) / 3, (Color.blue(accent) + 2 * 255) / 3);
        File file = new File(context.getFilesDir(), "lock.jpg");
        int wall = prefs.getInt("wall", 3);
        photo = wall == 3 ? Wallpaper.get(context) : wall == 2 && file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
        setContentDescription("Lock screen");
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CameraManager cameras = getContext().getSystemService(CameraManager.class);
        try {
            for (String id : cameras.getCameraIdList()) {
                if (Boolean.TRUE.equals(cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                    torchCamera = id;
                    break;
                }
            }
            cameras.registerTorchCallback(torchState, null);
        } catch (Exception ignored) { }
        tick.run();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        getContext().getSystemService(CameraManager.class).unregisterTorchCallback(torchState);
        super.onDetachedFromWindow();
    }

    void wake() {
        woke = System.currentTimeMillis();
        drag = 0;
        unlocked = false;
        removeCallbacks(tick);
        tick.run();
    }

    void setUnlocked(boolean value) {
        if (value != unlocked) {
            unlocked = value;
            if (value) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        invalidate();
    }

    private float unit() { return Math.min(getWidth(), getHeight()) / 390f; }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float u = unit();
        boolean wide = w > h;
        float lifted = Math.max(0, drag);
        float fade = Math.max(0, 1 - lifted / (h * 0.45f));

        int layer = canvas.saveLayerAlpha(0, 0, w, h, Math.round(255 * fade));
        canvas.translate(0, -lifted);
        background(canvas, w, h);

        words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.setShadowLayer(4 * u, 0, u, 0x55000000);
        Context c = getContext();
        BatteryManager battery = c.getSystemService(BatteryManager.class);
        int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        TelephonyManager phone = c.getSystemService(TelephonyManager.class);
        text(canvas, phone == null ? "" : phone.getNetworkOperatorName(), 24 * u, 30 * u, 13 * u, Color.WHITE, Paint.Align.LEFT);
        text(canvas, percent + "%", w - 24 * u, 30 * u, 13 * u, Color.WHITE, Paint.Align.RIGHT);

        AlarmManager.AlarmClockInfo alarm = c.getSystemService(AlarmManager.class).getNextAlarmClock();
        if (alarm != null && alarm.getTriggerTime() - System.currentTimeMillis() < 24 * 3600_000L) {
            text(canvas, "Alarm " + android.text.format.DateFormat.getTimeFormat(c).format(new Date(alarm.getTriggerTime())),
                24 * u, 62 * u, 15 * u, Color.WHITE, Paint.Align.LEFT);
        }
        if (face) face(canvas, w / 2f, (wide ? 34 : 108) * u, u);

        // hours over minutes, or side by side when the screen is on its side
        Date now = new Date();
        String hours = new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(c) ? "HH" : "hh", Locale.US).format(now);
        String minutes = new SimpleDateFormat("mm", Locale.US).format(now);
        float tall = wide ? h * 0.36f : Math.min(h * 0.14f, 130 * u);
        float top = wide ? h * 0.2f : 150 * u;
        float bottom;
        if (wide) {
            number(canvas, hours, w / 2f - tall * 0.8f, top, tall);
            number(canvas, minutes, w / 2f + tall * 0.8f, top, tall);
            bottom = top + tall;
        } else {
            number(canvas, hours, w / 2f, top, tall);
            number(canvas, minutes, w / 2f, top + tall * 1.14f, tall);
            bottom = top + tall * 2.14f;
        }
        String date = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now);
        if (battery.isCharging()) date += "  \u00b7  Charging " + percent + "%";
        text(canvas, date, w / 2f, bottom + 32 * u, 16 * u, Color.WHITE, Paint.Align.CENTER);

        // what is waiting, above the reader and the corner buttons
        float floor = sensor != null ? sensor[1] - sensor[2] - 44 * u : h - 130 * u;
        cards.clear();
        playSpot.setEmpty();
        float y = bottom + 50 * u;
        if (!wide) y = music(canvas, y, floor, u);
        if (!wide) notifications(canvas, y, floor, u);

        // corners: torch and camera
        float r = 27 * u, cy = h - 62 * u;
        torchSpot.set(28 * u, cy - r, 28 * u + 2 * r, cy + r);
        cameraSpot.set(w - 28 * u - 2 * r, cy - r, w - 28 * u, cy + r);
        round(torch ? tint : 0x73000000, torchSpot, r, canvas);
        round(0x73000000, cameraSpot, r, canvas);
        painter.icon(canvas, 4, torchSpot.centerX() - 12 * u, cy - 12 * u, 24 * u, torch ? 0xff1f1a26 : Color.WHITE);
        camera(canvas, cameraSpot.centerX(), cy, u);

        String unlock = words(sensor == null);
        if (sensor != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * u);
            paint.setColor(0xccffffff);
            canvas.drawCircle(sensor[0], sensor[1], sensor[2] * 1.3f, paint);
            paint.setStyle(Paint.Style.FILL);
            text(canvas, unlock, w / 2f, sensor[1] - sensor[2] * 1.3f - 12 * u, 14 * u, Color.WHITE, Paint.Align.CENTER);
        } else {
            text(canvas, unlock, w / 2f, h - 104 * u, 14 * u, Color.WHITE, Paint.Align.CENTER);
        }
        round(0xccffffff, new RectF(w / 2f - 46 * u, h - 14 * u, w / 2f + 46 * u, h - 9 * u), 3 * u, canvas);
        canvas.restoreToCount(layer);

        if (sensor != null && lifted < 4 * d) {
            // a real hole, so the system's own reader and its light come through
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawCircle(sensor[0], sensor[1], sensor[2] * 1.15f, paint);
            paint.setXfermode(null);
        }
        if (face && !unlocked && System.currentTimeMillis() - woke < 2600) postInvalidateOnAnimation();
    }

    private String words(boolean readerElsewhere) {
        android.app.KeyguardManager keyguard = getContext().getSystemService(android.app.KeyguardManager.class);
        if (!keyguard.isDeviceSecure()) return "Swipe up to open";
        if (unlocked) return face ? "Face recognised \u00b7 swipe up" : "Unlocked \u00b7 swipe up";
        if (face && System.currentTimeMillis() - woke < 2600) return "Looking for your face\u2026";
        if (!readerElsewhere) return face ? "Touch the sensor, or swipe up for PIN or face" : "Touch the sensor, or swipe up for PIN";
        if (fingerprint) return face ? "PIN, fingerprint or face" : "PIN or fingerprint";
        return face ? "Swipe up for PIN or face" : "Swipe up for PIN";
    }

    private void background(Canvas canvas, int w, int h) {
        paint.setStyle(Paint.Style.FILL);
        if (photo != null) {
            float scale = Math.max(w / (float) photo.getWidth(), h / (float) photo.getHeight());
            float pw = photo.getWidth() * scale, ph = photo.getHeight() * scale;
            canvas.drawBitmap(photo, null, new RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), paint);
            canvas.drawColor(0x33000000);
            return;
        }
        boolean red = prefs.getInt("wall", 3) == 1;
        paint.setShader(new LinearGradient(0, 0, 0, h,
            red ? new int[]{0xff5c0710, 0xffa3121c, 0xff3d040a} : new int[]{0xffc9677a, 0xff9d8fc0, 0xff4f86b8, 0xff23486e},
            null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        // layers of waves, or of hills in mist
        int layers = red ? 9 : 4;
        for (int i = 0; i < layers; i++) {
            float base = red ? h * (0.08f + 0.11f * i) : h * (0.55f + 0.12f * i);
            float swing = red ? h * 0.025f : h * 0.05f;
            path.rewind();
            path.moveTo(0, base);
            int bumps = red ? 6 : 2;
            float step = w / (float) bumps;
            for (int b = 0; b < bumps; b++) {
                float side = (b + i) % 2 == 0 ? -swing : swing;
                path.quadTo(step * (b + 0.5f), base + side, step * (b + 1), base);
            }
            path.lineTo(w, h);
            path.lineTo(0, h);
            path.close();
            paint.setColor(red ? (i % 2 == 0 ? 0x33ff4d4d : 0x40000000) : 0x2e0d2440);
            canvas.drawPath(path, paint);
        }
    }

    private void number(Canvas canvas, String two, float centre, float top, float tall) {
        float scale = tall / 160f;
        boolean bold = prefs.getInt("clock", 0) == 1;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(bold ? 24 : 11);
        paint.setColor(tint);
        for (int i = 0; i < two.length(); i++) {
            canvas.save();
            canvas.translate(centre + (i == 0 ? -104 : 4) * scale, top);
            canvas.scale(scale, scale);
            canvas.drawPath(digit(two.charAt(i) - '0'), paint);
            canvas.restore();
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private Path digit(int n) {
        path.rewind();
        String[] p = DIGITS[n].split(" ");
        for (int i = 0; i < p.length; ) {
            char what = p[i++].charAt(0);
            int count = what == 'C' ? 6 : what == 'O' ? 4 : what == 'R' ? 5 : 2;
            float[] v = new float[count];
            for (int k = 0; k < count; k++) v[k] = Float.parseFloat(p[i++]);
            if (what == 'M') path.moveTo(v[0], v[1]);
            else if (what == 'L') path.lineTo(v[0], v[1]);
            else if (what == 'C') path.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5]);
            else if (what == 'O') path.addOval(new RectF(v[0], v[1], v[2], v[3]), Path.Direction.CW);
            else path.addRoundRect(new RectF(v[0], v[1], v[2], v[3]), v[4], v[4], Path.Direction.CW);
        }
        return path;
    }

    /** A face in a ring: the ring sweeps while looking and closes when the phone unlocks. */
    private void face(Canvas canvas, float x, float y, float u) {
        long age = System.currentTimeMillis() - woke;
        boolean looking = !unlocked && age < 2600;
        round(0x73000000, new RectF(x - 27 * u, y - 27 * u, x + 27 * u, y + 27 * u), 27 * u, canvas);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.5f * u);
        paint.setColor(unlocked ? 0xff7ee08a : tint);
        RectF ring = new RectF(x - 23 * u, y - 23 * u, x + 23 * u, y + 23 * u);
        if (unlocked) {
            canvas.drawOval(ring, paint);
            path.rewind();
            path.moveTo(x - 9 * u, y);
            path.lineTo(x - 2 * u, y + 7 * u);
            path.lineTo(x + 10 * u, y - 7 * u);
            canvas.drawPath(path, paint);
        } else {
            if (looking) {
                float turn = age * 0.36f % 360;
                canvas.drawArc(ring, turn, 80, false, paint);
                canvas.drawArc(ring, turn + 180, 80, false, paint);
            }
            paint.setColor(Color.WHITE);
            canvas.drawPoint(x - 6 * u, y - 5 * u, paint);
            canvas.drawPoint(x + 6 * u, y - 5 * u, paint);
            canvas.drawArc(new RectF(x - 8 * u, y - 4 * u, x + 8 * u, y + 9 * u), 30, 120, false, paint);
            if (looking) {
                // the scan line
                float sweep = y + (float) Math.sin(age / 190.0) * 14 * u;
                paint.setColor(tint & 0xaaffffff);
                canvas.drawLine(x - 15 * u, sweep, x + 15 * u, sweep, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private float music(Canvas canvas, float y, float floor, float u) {
        String title = Controls.meta(media, MediaMetadata.METADATA_KEY_TITLE);
        if (title.isEmpty() || y + 62 * u > floor) return y;
        RectF card = new RectF(20 * u, y, getWidth() - 20 * u, y + 62 * u);
        round(0x8c000000, card, 22 * u, canvas);
        line(canvas, title, card.left + 18 * u, y + 27 * u, 15 * u, Color.WHITE, card.width() - 90 * u);
        line(canvas, Controls.meta(media, MediaMetadata.METADATA_KEY_ARTIST), card.left + 18 * u, y + 47 * u, 13 * u, 0xbbffffff, card.width() - 90 * u);
        playSpot.set(card.right - 54 * u, y + 11 * u, card.right - 14 * u, y + 51 * u);
        round(tint, playSpot, 20 * u, canvas);
        paint.setColor(0xff1f1a26);
        float x = playSpot.centerX(), cy = playSpot.centerY();
        if (Controls.playing(media)) {
            canvas.drawRect(x - 6 * u, cy - 7 * u, x - 2 * u, cy + 7 * u, paint);
            canvas.drawRect(x + 2 * u, cy - 7 * u, x + 6 * u, cy + 7 * u, paint);
        } else {
            path.rewind();
            path.moveTo(x - 4 * u, cy - 8 * u);
            path.lineTo(x + 8 * u, cy);
            path.lineTo(x - 4 * u, cy + 8 * u);
            path.close();
            canvas.drawPath(path, paint);
        }
        return y + 70 * u;
    }

    private void notifications(Canvas canvas, float y, float floor, float u) {
        boolean content = prefs.getBoolean("lock_text", false);
        int left = notes.size();
        for (Row note : notes) {
            if (y + 56 * u > floor) break;
            RectF card = new RectF(20 * u, y, getWidth() - 20 * u, y + 56 * u);
            round(0x8c000000, card, 20 * u, canvas);
            if (note.icon != null) {
                canvas.drawBitmap(note.icon, null, new RectF(card.left + 14 * u, y + 14 * u, card.left + 42 * u, y + 42 * u), paint);
            }
            float x = card.left + 54 * u, room = card.width() - 110 * u;
            line(canvas, content ? note.title : note.app, x, y + 24 * u, 14 * u, Color.WHITE, room);
            line(canvas, content ? note.text.replace('\n', ' ') : "Unlock to read", x, y + 43 * u, 12.5f * u, 0xbbffffff, room);
            text(canvas, note.time, card.right - 16 * u, y + 24 * u, 12 * u, 0xbbffffff, Paint.Align.RIGHT);
            cards.add(card);
            y += 63 * u;
            left--;
        }
        if (left > 0 && y + 20 * u <= floor) text(canvas, "+ " + left + " more", getWidth() / 2f, y + 12 * u, 13 * u, 0xddffffff, Paint.Align.CENTER);
    }

    private void camera(Canvas canvas, float x, float y, float u) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * u);
        paint.setColor(Color.WHITE);
        canvas.drawRoundRect(x - 11 * u, y - 7 * u, x + 11 * u, y + 9 * u, 3 * u, 3 * u, paint);
        canvas.drawCircle(x, y + u, 4 * u, paint);
        canvas.drawLine(x - 4 * u, y - 10 * u, x + 4 * u, y - 10 * u, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void round(int colour, RectF box, float radius, Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        canvas.drawRoundRect(box, radius, radius, paint);
    }

    private void text(Canvas canvas, String value, float x, float y, float size, int colour, Paint.Align align) {
        words.setTextSize(size);
        words.setColor(colour);
        words.setTextAlign(align);
        canvas.drawText(value, x, y, words);
    }

    private void line(Canvas canvas, String value, float x, float y, float size, int colour, float room) {
        words.setTextSize(size);
        String cut = TextUtils.ellipsize(value, words, room, TextUtils.TruncateAt.END).toString();
        text(canvas, cut, x, y, size, colour, Paint.Align.LEFT);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                moved = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(x - downX, y - downY) > 10 * d) moved = true;
                if (moved) drag = Math.max(0, downY - y);
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
                if (drag > 90 * d) leave();
                else if (moved && y - downY > 60 * d) { drag = 0; owner.panel(); }
                else if (!moved) { performClick(); tapped(x, y); }
                else settle();
                break;
            case MotionEvent.ACTION_CANCEL:
                settle();
                break;
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    private void tapped(float x, float y) {
        if (torchSpot.contains(x, y) && torchCamera != null) {
            try { getContext().getSystemService(CameraManager.class).setTorchMode(torchCamera, !torch); } catch (Exception ignored) { }
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } else if (cameraSpot.contains(x, y)) {
            owner.camera();
        } else if (playSpot.contains(x, y) && media != null) {
            if (Controls.playing(media)) media.getTransportControls().pause();
            else media.getTransportControls().play();
            postDelayed(() -> { media = controls.media(); invalidate(); }, 250);
        } else {
            for (RectF card : cards) {
                if (card.contains(x, y)) { leave(); return; }
            }
        }
    }

    private void animateDrag(float to, Runnable then) {
        ValueAnimator a = ValueAnimator.ofFloat(drag, to);
        a.setDuration(220);
        a.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        a.addUpdateListener(v -> { drag = (float) v.getAnimatedValue(); invalidate(); });
        if (then != null) {
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) { post(then); }
            });
        }
        a.start();
    }

    private void settle() { animateDrag(0, null); }

    private void leave() { animateDrag(getHeight() * 0.5f, owner::unlock); }
}
