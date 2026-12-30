package com.ibop.quickpanel;

import android.Manifest;
import android.app.NotificationManager;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.res.Configuration;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.PowerManager;
import android.provider.MediaStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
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
import java.util.List;
import java.lang.reflect.Method;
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
        if (wifiOn()) m |= 1;
        if (bluetoothOn()) m |= 1 << 1;
        int filter = c.getSystemService(NotificationManager.class).getCurrentInterruptionFilter();
        if (filter > NotificationManager.INTERRUPTION_FILTER_ALL) m |= 1 << 2;
        if (torchOn) m |= 1 << 4;
        if (hotspotOn()) m |= 1 << 10;
        if (global(Settings.Global.AIRPLANE_MODE_ON) != 0) m |= 1 << 7;
        if (Settings.System.getInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) != 0) m |= 1 << 8;
        LocationManager loc = c.getSystemService(LocationManager.class);
        if (loc.isProviderEnabled(LocationManager.GPS_PROVIDER) || loc.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) m |= 1 << 11;
        if (global("mobile_data") != 0) m |= 1 << 12;
        if (c.getSystemService(PowerManager.class).isPowerSaveMode()) m |= 1 << 13;
        if ((c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) m |= 1 << 14;
        if (c.getSystemService(AudioManager.class).getRingerMode() != AudioManager.RINGER_MODE_NORMAL) m |= 1 << 15;
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(c);
        if (nfc != null && nfc.isEnabled()) m |= 1 << 16;
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) m |= 1 << 19;
        return m;
    }

    boolean wifiOn() { return c.getApplicationContext().getSystemService(WifiManager.class).isWifiEnabled(); }
    boolean bluetoothOn() { return global("bluetooth_on") != 0; }

    /** Returns true if the panel should close because another screen was opened. */
    boolean tap(int tile) {
        boolean on = (mask() & (1 << tile)) != 0;
        switch (tile) {
            case 0: return !setWifi(!on) && viaSystemTile(tile);
            case 1: return !setBluetooth(!on) && viaSystemTile(tile);
            case 2: {
                NotificationManager n = c.getSystemService(NotificationManager.class);
                if (!n.isNotificationPolicyAccessGranted()) return open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
                n.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_ALL : NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                return false;
            }
            case 4: toggleTorch(!on); return false;
            case 8:
                if (!Settings.System.canWrite(c)) return requestWrite();
                Settings.System.putInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, on ? 0 : 1);
                return false;
            case 7: case 10: case 11: case 12: case 13: case 14: return viaSystemTile(tile);
            case 15: {
                AudioManager audio = c.getSystemService(AudioManager.class);
                // ring, then vibrate, then silent
                int mode = audio.getRingerMode();
                int next = mode == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                    : mode == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT : AudioManager.RINGER_MODE_NORMAL;
                try {
                    audio.setRingerMode(next);
                    say(next == AudioManager.RINGER_MODE_NORMAL ? "Ring" : next == AudioManager.RINGER_MODE_VIBRATE ? "Vibrate" : "Silent");
                } catch (SecurityException e) { return open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); }
                return false;
            }
            case 16: case 19: return viaSystemTile(tile);
            default: return longPress(tile);
        }
    }

    /** Allowed directly because the app targets Android 9. */
    @SuppressWarnings("deprecation")
    private boolean setWifi(boolean on) {
        try { return c.getApplicationContext().getSystemService(WifiManager.class).setWifiEnabled(on); }
        catch (SecurityException e) { return false; }
    }

    @SuppressWarnings("deprecation")
    private boolean setBluetooth(boolean on) {
        BluetoothAdapter adapter = c.getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null) return false;
        try { return on ? adapter.enable() : adapter.disable(); }
        catch (SecurityException e) { return false; }
    }

    /** The panel stays open while the system tile is pressed behind it. */
    private boolean viaSystemTile(int tile) {
        String[] labels;
        switch (tile) {
            case 0: labels = new String[]{"wi-fi", "wlan"}; break;
            case 1: labels = new String[]{"bluetooth"}; break;
            case 7: labels = new String[]{"airplane mode", "aeroplane mode", "flight mode"}; break;
            case 10: labels = new String[]{"hotspot", "personal hotspot"}; break;
            case 11: labels = new String[]{"location", "gps"}; break;
            case 12: labels = new String[]{"mobile data", "cellular data"}; break;
            case 13: labels = new String[]{"battery saver", "power saving mode", "power saving"}; break;
            case 14: labels = new String[]{"dark theme", "dark mode"}; break;
            case 16: labels = new String[]{"nfc"}; break;
            case 19: labels = new String[]{"data saver"}; break;
            default: return longPress(tile);
        }
        boolean started = PanelService.tapSystemTile(labels, () -> {
            say("No \"" + labels[0] + "\" tile found. Add it to your phone's own quick settings.");
            longPress(tile);
        });
        return !started && longPress(tile);
    }

    @SuppressWarnings({"deprecation", "JavaReflectionMemberAccess"})
    private boolean hotspotOn() {
        try {
            WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
            return (Boolean) WifiManager.class.getMethod("isWifiApEnabled").invoke(wifi);
        } catch (Exception e) { return false; }
    }

    boolean longPress(int tile) {
        String[] actions = {
            Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS, Settings.ACTION_SOUND_SETTINGS,
            "com.google.android.gms.settings.NEARBY_SHARING", Settings.ACTION_SETTINGS, Settings.ACTION_CAST_SETTINGS,
            AlarmClock.ACTION_SHOW_ALARMS, Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS,
            Settings.ACTION_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_BATTERY_SAVER_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS,
            Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_NFC_SETTINGS, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
            Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_DATA_USAGE_SETTINGS,
        };
        return open(actions[tile]);
    }

    // ---- Wi-Fi and Bluetooth mini lists ----

    boolean granted(String permission) { return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    private static String clean(String ssid) {
        if (ssid == null || ssid.equals("<unknown ssid>")) return "";
        return ssid.replaceAll("^\"|\"$", "");
    }

    /** Name of the connected network. Android only tells apps that hold the location permission. */
    @SuppressWarnings("deprecation")
    String wifiName() {
        WifiInfo info = c.getApplicationContext().getSystemService(WifiManager.class).getConnectionInfo();
        return info == null || info.getNetworkId() == -1 ? "" : clean(info.getSSID());
    }

    private Row setup(String title, String sub) {
        return Row.simple(title, sub, false, () -> {
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        });
    }

    @SuppressWarnings("deprecation")
    void scanWifi() {
        try { c.getApplicationContext().getSystemService(WifiManager.class).startScan(); } catch (SecurityException ignored) { }
    }

    List<Row> wifiRows() {
        List<Row> out = new ArrayList<>();
        if (!wifiOn()) return out;
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            out.add(setup("Allow location", "Android needs it to list networks"));
            return out;
        }
        String current = wifiName();
        List<ScanResult> found = new ArrayList<>(c.getApplicationContext().getSystemService(WifiManager.class).getScanResults());
        found.sort((a, b) -> Integer.compare(b.level, a.level));
        Set<String> seen = new HashSet<>();
        for (ScanResult r : found) {
            String name = r.SSID;
            if (name == null || name.isEmpty() || !seen.add(name)) continue;
            boolean connected = name.equals(current);
            boolean wpa3 = r.capabilities.contains("SAE") && !r.capabilities.contains("PSK");
            boolean secured = r.capabilities.contains("PSK") || wpa3 || r.capabilities.contains("EAP") || r.capabilities.contains("WEP");
            String type = !secured ? "open" : wpa3 ? "wpa3" : r.capabilities.contains("PSK") ? "wpa2" : "";
            String strength = r.level > -55 ? "Strong" : r.level > -70 ? "Good" : "Weak";
            Row row = Row.simple(name, (connected ? "Connected" : secured ? "Secured" : "Open") + " \u00b7 " + strength, connected,
                () -> join(name, type, connected));
            out.add(connected ? 0 : out.size(), row);
        }
        if (out.isEmpty()) out.add(Row.simple("No networks found yet", "Check that location is switched on", false, () -> false));
        return out;
    }

    @SuppressWarnings("deprecation")
    private boolean join(String name, String type, boolean connected) {
        if (connected || type.isEmpty()) return open(Settings.ACTION_WIFI_SETTINGS);
        WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
        try {
            List<WifiConfiguration> saved = wifi.getConfiguredNetworks();
            if (saved != null) {
                for (WifiConfiguration known : saved) {
                    if (clean(known.SSID).equals(name) && wifi.enableNetwork(known.networkId, true)) {
                        say("Connecting to " + name);
                        return false;
                    }
                }
            }
        } catch (SecurityException ignored) { }
        if (type.equals("open")) {
            if (!connect(c, name, null)) return open(Settings.ACTION_WIFI_SETTINGS);
            say("Connecting to " + name);
            return false;
        }
        if (type.equals("wpa3")) return open(Settings.ACTION_WIFI_SETTINGS);
        c.startActivity(new Intent(c, PasswordActivity.class).putExtra("ssid", name).putExtra("type", type)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
    }

    /** Joins an open network (password null) or a WPA2 one. */
    @SuppressWarnings("deprecation")
    static boolean connect(Context context, String name, String password) {
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        WifiConfiguration config = new WifiConfiguration();
        config.SSID = "\"" + name + "\"";
        if (password == null) {
            config.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        } else {
            // 64 hex digits is a raw key and must not be quoted
            config.preSharedKey = password.matches("[0-9a-fA-F]{64}") ? password : "\"" + password + "\"";
        }
        try {
            int id = wifi.addNetwork(config);
            return id != -1 && wifi.enableNetwork(id, true);
        } catch (SecurityException e) { return false; }
    }

    List<Row> bluetoothRows() {
        List<Row> out = new ArrayList<>();
        if (!bluetoothOn()) return out;
        if (Build.VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            out.add(setup("Allow nearby devices", "Needed to list paired devices"));
            return out;
        }
        BluetoothAdapter adapter = c.getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null) return out;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            boolean connected = false;
            String battery = "";
            try {
                connected = (Boolean) BluetoothDevice.class.getMethod("isConnected").invoke(d);
                int level = (Integer) BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
                if (connected && level >= 0) battery = " \u00b7 " + level + "% battery";
            } catch (Exception ignored) { }
            Row row = Row.simple(d.getName() == null ? d.getAddress() : d.getName(),
                (connected ? "Connected" : "Paired") + battery, connected, () -> open(Settings.ACTION_BLUETOOTH_SETTINGS));
            out.add(connected ? 0 : out.size(), row);
        }
        if (out.isEmpty()) out.add(Row.simple("No paired devices", "Tap to pair one", false, () -> open(Settings.ACTION_BLUETOOTH_SETTINGS)));
        return out;
    }

    // ---- volumes, in the order the engine draws them after brightness

    private static final int[] STREAMS = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_VOICE_CALL,
        AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};

    private int lowest(int stream) {
        return Build.VERSION.SDK_INT >= 28 ? c.getSystemService(AudioManager.class).getStreamMinVolume(stream) : 0;
    }

    /** Brightness, then media, call, ring, notification and alarm volume, each 0..1. */
    float[] levels() {
        AudioManager audio = c.getSystemService(AudioManager.class);
        float[] out = new float[6];
        out[0] = brightness();
        for (int i = 0; i < STREAMS.length; i++) {
            int low = lowest(STREAMS[i]), high = audio.getStreamMaxVolume(STREAMS[i]);
            out[i + 1] = Math.max(0, audio.getStreamVolume(STREAMS[i]) - low) / (float) Math.max(1, high - low);
        }
        return out;
    }

    /** `which` counts as in levels(): 1 is media. Returns true if a settings screen had to be opened. */
    boolean setVolume(int which, float value) {
        AudioManager audio = c.getSystemService(AudioManager.class);
        int stream = STREAMS[which - 1];
        int low = lowest(stream), high = audio.getStreamMaxVolume(stream);
        try {
            audio.setStreamVolume(stream, low + Math.round(value * (high - low)), 0);
        } catch (SecurityException e) {
            // silencing the ringer counts as Do Not Disturb
            return open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        }
        return false;
    }

    boolean ringMuted() {
        AudioManager audio = c.getSystemService(AudioManager.class);
        return audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_RING) == 0;
    }

    /** Where music is coming out. */
    String output() {
        String wired = null;
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int type = d.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return String.valueOf(d.getProductName());
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) wired = "Headphones";
            if (type == AudioDeviceInfo.TYPE_USB_HEADSET) wired = "USB headset";
        }
        return wired != null ? wired : "Phone speaker";
    }

    private void toggleTorch(boolean on) {
        try {
            for (String id : camera.getCameraIdList()) {
                Boolean flash = camera.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) { camera.setTorchMode(id, on); torchOn = on; return; }
            }
        } catch (Exception e) { say("Torch is not available"); }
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

    static boolean shizukuReady() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Exception e) { return false; }
    }

    /** Runs a command with adb's rights, if Shizuku is running and has allowed us. */
    static boolean shell(String command) {
        try {
            if (!shizukuReady()) return false;
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            m.invoke(null, new String[]{"sh", "-c", command}, null, null);
            return true;
        } catch (Exception e) {
            android.util.Log.w("QuickPanel", "Shizuku command failed", e);
            return false;
        }
    }
}
