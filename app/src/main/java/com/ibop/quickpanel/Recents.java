package com.ibop.quickpanel;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The apps that were actually on screen since the phone started, newest first: what the system's
 * own recents would show. The accessibility service reports them. Previews stay in memory.
 */
final class Recents {
    static final class App {
        String pkg, name;
        Drawable icon;
        Bitmap preview;
    }

    static final android.util.LruCache<String, Bitmap> previews = new android.util.LruCache<>(12);

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("recents", Context.MODE_PRIVATE); }

    static String launcher(Context c) {
        ResolveInfo home = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return home == null || home.activityInfo == null ? "" : home.activityInfo.packageName;
    }

    /** A real screen, as opposed to a keyboard, popup or toast of some app. */
    static boolean activity(Context c, String pkg, CharSequence name) {
        if (name == null) return false;
        try {
            c.getPackageManager().getActivityInfo(new ComponentName(pkg, name.toString()), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static List<String> saved(Context c) {
        SharedPreferences s = store(c);
        // a restart empties the list, as it does the system's
        long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        String list = Math.abs(boot - s.getLong("boot", 0)) < 60_000 ? s.getString("list", "") : "";
        return new ArrayList<>(list.isEmpty() ? new ArrayList<String>() : Arrays.asList(list.split(",")));
    }

    private static void save(Context c, List<String> list) {
        store(c).edit().putLong("boot", System.currentTimeMillis() - SystemClock.elapsedRealtime())
            .putString("list", String.join(",", list)).apply();
    }

    static boolean listed(Context c, String pkg) { return saved(c).contains(pkg); }

    static void opened(Context c, String pkg) {
        List<String> list = saved(c);
        if (!list.isEmpty() && list.get(0).equals(pkg)) return;
        list.remove(pkg);
        list.add(0, pkg);
        while (list.size() > 15) list.remove(list.size() - 1);
        save(c, list);
    }

    static List<App> load(Context c) {
        PackageManager pm = c.getPackageManager();
        List<App> out = new ArrayList<>();
        for (String pkg : saved(c)) {
            try {
                App app = new App();
                app.pkg = pkg;
                app.name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                app.icon = pm.getApplicationIcon(pkg);
                app.preview = previews.get(pkg);
                out.add(app);
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return out;
    }

    /** Takes it off the list and frees what Android lets one app free of another. */
    static void close(Context c, String pkg) {
        List<String> list = saved(c);
        list.remove(pkg);
        save(c, list);
        previews.remove(pkg);
        // with Shizuku it can really be stopped
        if (!Controls.shell("am force-stop " + Controls.quote(pkg))) {
            c.getSystemService(ActivityManager.class).killBackgroundProcesses(pkg);
        }
    }

    static void open(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }
}
