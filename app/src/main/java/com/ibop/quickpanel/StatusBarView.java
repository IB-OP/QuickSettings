package com.ibop.quickpanel;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.provider.Settings;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.view.View;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Our own status bar, drawn over the system's. Its notification icons follow the panel exactly. */
final class StatusBarView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Painter painter = new Painter();
    private List<Drawable> icons = new ArrayList<>();
    private boolean systemBarHidden, charging, wifi, mobile, airplane, bluetooth, quiet;
    private int battery = 100, signal;
    private String time = "";

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                battery = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / Math.max(1, intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            }
            read();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { read(); postDelayed(this, 3000); }
    };

    StatusBarView(Context context) { super(context); }

    void setSystemBarHidden(boolean hidden) {
        if (hidden != systemBarHidden) { systemBarHidden = hidden; invalidate(); }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        getContext().registerReceiver(changes, filter);
        MediaListener.statusChanged = this::read;
        tick.run();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        MediaListener.statusChanged = null;
        getContext().unregisterReceiver(changes);
        super.onDetachedFromWindow();
    }

    private void read() {
        Context c = getContext();
        time = android.text.format.DateFormat.getTimeFormat(c).format(new Date());
        airplane = Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        bluetooth = Settings.Global.getInt(c.getContentResolver(), "bluetooth_on", 0) != 0;
        quiet = c.getSystemService(NotificationManager.class).getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL;
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities network = cm.getNetworkCapabilities(cm.getActiveNetwork());
        wifi = network != null && network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        mobile = false;
        try {
            TelephonyManager phone = c.getSystemService(TelephonyManager.class);
            if (!airplane && phone.getSimState() == TelephonyManager.SIM_STATE_READY) {
                mobile = true;
                SignalStrength s = android.os.Build.VERSION.SDK_INT >= 28 ? phone.getSignalStrength() : null;
                signal = s == null ? 4 : s.getLevel();
            }
        } catch (SecurityException ignored) { signal = 4; }
        icons = MediaListener.statusIcons();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        // leave video, games, landscape and the lock screen to the system
        if (systemBarHidden || getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || getContext().getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
        boolean dark = Looks.dark(getContext());
        int fg = dark ? 0xfff3eefa : 0xff1f1a26;
        canvas.drawColor(dark ? 0xff000000 : 0xfff4f0f6);
        float d = getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.scale(d, d);
        float width = getWidth() / d, mid = getHeight() / d / 2;

        paint.setColor(fg);
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(13.5f);
        canvas.drawText(time, 16, mid + 5, paint);
        float x = 16 + paint.measureText(time) + 8;
        for (Drawable icon : icons) {
            // stop short of a camera in the middle
            if (x + 15 > width * 0.4f) break;
            icon.setTint(fg);
            icon.setBounds((int) x, (int) (mid - 7), (int) x + 14, (int) (mid + 7));
            icon.draw(canvas);
            x += 18;
        }

        float right = width - 14;
        // battery
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        box.set(right - 22, mid - 5.5f, right - 3, mid + 5.5f);
        canvas.drawRoundRect(box, 3, 3, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawRect(right - 2, mid - 2.5f, right, mid + 2.5f, paint);
        paint.setColor(charging ? 0xff3ccf6e : battery <= 15 ? 0xffe5484d : fg);
        canvas.drawRect(right - 20.5f, mid - 4, right - 20.5f + 16 * battery / 100f, mid + 4, paint);
        right -= 27;
        paint.setColor(fg);
        paint.setTextSize(12);
        String percent = battery + "%";
        right -= paint.measureText(percent);
        canvas.drawText(percent, right, mid + 4.5f, paint);
        right -= 7;
        if (mobile) {
            for (int bar = 3; bar >= 0; bar--) {
                paint.setColor(bar < signal ? fg : fg & 0x55ffffff);
                canvas.drawRect(right - 2.5f, mid + 5 - 3 - bar * 2.4f, right, mid + 5, paint);
                right -= 3.6f;
            }
            right -= 5;
        }
        // wifi, bluetooth, do not disturb, airplane: the panel's own icons
        boolean[] shown = {wifi, bluetooth, quiet, airplane};
        int[] ids = {0, 1, 2, 7};
        for (int i = 0; i < ids.length; i++) {
            if (!shown[i]) continue;
            right -= 14;
            painter.icon(canvas, ids[i], right, mid - 7, 14, fg);
            right -= 4;
        }
        canvas.restore();
    }
}
