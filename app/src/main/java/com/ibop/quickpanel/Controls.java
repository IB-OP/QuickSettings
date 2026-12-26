package com.ibop.quickpanel;

import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.wifi.WifiManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.List;
import rikka.shizuku.Shizuku;

/** The Android side of each tile. Tile numbers match LABELS in core/src/lib.rs. */
final class Controls {
    private final Context c;
    private boolean torchOn;
    private final CameraManager camera;
    private final CameraManager.TorchCallback torch = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { torchOn = on; }
    };

    Controls(Context context) {
        c = context;
        camera = c.getSystemService(CameraManager.class);
        camera.registerTorchCallback(torch, new Handler(Looper.getMainLooper()));
    }

    void release() { camera.unregisterTorchCallback(torch); }

    private int global(String key) { return Settings.Global.getInt(c.getContentResolver(), key, 0); }

    int mask() {
        int m = 0;
        WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi.isWifiEnabled()) m |= 1;
        if (global("bluetooth_on") != 0) m |= 1 << 1;
        int filter = c.getSystemService(NotificationManager.class).getCurrentInterruptionFilter();
        if (filter > NotificationManager.INTERRUPTION_FILTER_ALL) m |= 1 << 2;
        if (torchOn) m |= 1 << 4;
        if (global(Settings.Global.AIRPLANE_MODE_ON) != 0) m |= 1 << 7;
        if (Settings.System.getInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) != 0) m |= 1 << 8;
        LocationManager loc = c.getSystemService(LocationManager.class);
        if (loc.isProviderEnabled(LocationManager.GPS_PROVIDER) || loc.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) m |= 1 << 11;
        return m;
    }

    /** Returns true if the panel should close because another screen was opened. */
    boolean tap(int tile) {
        boolean on = (mask() & (1 << tile)) != 0;
        switch (tile) {
            case 0: return !shell("svc wifi " + (on ? "disable" : "enable")) && open(Settings.ACTION_WIFI_SETTINGS);
            case 1: return !shell("cmd bluetooth_manager " + (on ? "disable" : "enable")) && open(Settings.ACTION_BLUETOOTH_SETTINGS);
            case 2: {
                NotificationManager n = c.getSystemService(NotificationManager.class);
                if (!n.isNotificationPolicyAccessGranted()) return open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
                n.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_ALL : NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                return false;
            }
            case 4: toggleTorch(!on); return false;
            case 7: return !shell("cmd connectivity airplane-mode " + (on ? "disable" : "enable")) && open(Settings.ACTION_AIRPLANE_MODE_SETTINGS);
            case 8:
                if (!Settings.System.canWrite(c)) return requestWrite();
                Settings.System.putInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, on ? 0 : 1);
                return false;
            case 11: return !shell("cmd location set-location-enabled " + !on) && open(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            default: return longPress(tile);
        }
    }

    boolean longPress(int tile) {
        String[] actions = {
            Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SOUND_SETTINGS,
            "com.google.android.gms.settings.NEARBY_SHARING", Settings.ACTION_SETTINGS, Settings.ACTION_CAST_SETTINGS,
            AlarmClock.ACTION_SHOW_ALARMS, Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS,
            Settings.ACTION_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        };
        return open(actions[tile]);
    }

    private void toggleTorch(boolean on) {
        try {
            for (String id : camera.getCameraIdList()) {
                Boolean flash = camera.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) { camera.setTorchMode(id, on); torchOn = on; return; }
            }
        } catch (Exception e) { say("Torch is not available"); }
    }

    /** Runs a command through Shizuku. False if Shizuku is not running or not allowed. */
    private boolean shell(String command) {
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return false;
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            m.invoke(null, new String[]{"sh", "-c", command}, null, null);
            return true;
        } catch (Exception e) { return false; }
    }

    boolean open(String action) {
        try {
            c.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        return true;
    }

    private boolean requestWrite() {
        c.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
            android.net.Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
    }

    /** What the connection can actually do, not just whether a radio is on. */
    String internet() {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (n == null) return "Not connected";
        if (n.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) return "Sign-in needed";
        if (!n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return "No internet";
        if (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
        if (n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile data";
        return "Connected";
    }

    float brightness() {
        return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
    }

    boolean setBrightness(float value) {
        if (!Settings.System.canWrite(c)) return requestWrite();
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(1, Math.round(value * 255)));
        return false;
    }

    String battery() {
        return c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%";
    }

    MediaController media() {
        try {
            List<MediaController> list = c.getSystemService(MediaSessionManager.class)
                .getActiveSessions(new ComponentName(c, MediaListener.class));
            return list.isEmpty() ? null : list.get(0);
        } catch (SecurityException e) { return null; }
    }

    static boolean playing(MediaController m) {
        PlaybackState s = m == null ? null : m.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    static String meta(MediaController m, String key) {
        MediaMetadata d = m == null ? null : m.getMetadata();
        String v = d == null ? null : d.getString(key);
        return v == null ? "" : v;
    }

    void say(String text) { Toast.makeText(c, text, Toast.LENGTH_SHORT).show(); }
}
