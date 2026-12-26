package com.ibop.quickpanel;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Android's own banners can only be switched off for the whole phone, through a protected setting.
 * The permission for it comes from Shizuku or one adb command, and both are needed only once.
 */
final class SystemPopups {
    private static final String KEY = "heads_up_notifications_enabled";

    static boolean hidden(Context c) { return Settings.Global.getInt(c.getContentResolver(), KEY, 1) == 0; }

    /** False if the app has no way to change the setting yet. */
    static boolean setHidden(Context c, boolean hide) {
        if (c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
            return Settings.Global.putInt(c.getContentResolver(), KEY, hide ? 0 : 1);
        }
        // keep the permission for next time, so Shizuku is not needed again
        return Controls.shell("pm grant " + c.getPackageName() + " " + Manifest.permission.WRITE_SECURE_SETTINGS
            + "; settings put global " + KEY + " " + (hide ? 0 : 1));
    }
}
