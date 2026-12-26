package com.ibop.quickpanel;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Process;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Android keeps its own recent tasks to itself, so this is built from usage access: which apps
 * were on screen, newest first. Previews are screenshots held in memory only.
 */
final class Recents {
    static final class App {
        String pkg, name;
        Drawable icon;
        Bitmap preview;
    }

    static final android.util.LruCache<String, Bitmap> previews = new android.util.LruCache<>(12);

    static boolean allowed(Context c) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private static SharedPreferences closed(Context c) { return c.getSharedPreferences("closed", Context.MODE_PRIVATE); }

    static String launcher(Context c) {
        ResolveInfo home = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return home == null || home.activityInfo == null ? "" : home.activityInfo.packageName;
    }

    static List<App> load(Context c) {
        long now = System.currentTimeMillis();
        UsageEvents events = c.getSystemService(UsageStatsManager.class).queryEvents(now - 24 * 3600_000L, now);
        Map<String, Long> seen = new HashMap<>();
        UsageEvents.Event e = new UsageEvents.Event();
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) seen.put(e.getPackageName(), e.getTimeStamp());
        }
        List<String> order = new ArrayList<>(seen.keySet());
        order.sort((a, b) -> Long.compare(seen.get(b), seen.get(a)));
        PackageManager pm = c.getPackageManager();
        String home = launcher(c);
        SharedPreferences gone = closed(c);
        List<App> out = new ArrayList<>();
        for (String pkg : order) {
            if (pkg.equals(c.getPackageName()) || pkg.equals(home) || pm.getLaunchIntentForPackage(pkg) == null) continue;
            // swiped away and not used since
            if (seen.get(pkg) <= gone.getLong(pkg, 0)) continue;
            try {
                App app = new App();
                app.pkg = pkg;
                app.name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                app.icon = pm.getApplicationIcon(pkg);
                app.preview = previews.get(pkg);
                out.add(app);
            } catch (PackageManager.NameNotFoundException ignored) { }
            if (out.size() == 15) break;
        }
        return out;
    }

    /** Takes it off the list and frees what Android lets one app free of another. */
    static void close(Context c, String pkg) {
        closed(c).edit().putLong(pkg, System.currentTimeMillis()).apply();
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
