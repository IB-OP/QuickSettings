package com.ibop.quickpanel;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Android's own heads-up banners. Hiding them needs a permission an app cannot ask for on screen:
 * it is given once, through Shizuku or with one adb command from a computer.
 */
final class SystemPopups {
    private static final String KEY = "heads_up_notifications_enabled";
    private SystemPopups() { }

    static boolean hidden(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), KEY, 1) == 0;
    }

    /** False if the permission is still missing. */
    static boolean setHidden(Context context, boolean hide) {
        int value = hide ? 0 : 1;
        String permission = Manifest.permission.WRITE_SECURE_SETTINGS;
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            return Settings.Global.putInt(context.getContentResolver(), KEY, value);
        }
        // Shizuku can do it directly, and leaves the app able to from then on
        return Controls.shell("pm grant " + context.getPackageName() + " " + permission
            + "; settings put global " + KEY + " " + value);
    }
}
