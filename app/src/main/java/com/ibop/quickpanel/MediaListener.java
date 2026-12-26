package com.ibop.quickpanel;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Notification access: supplies the notification list and lets the panel see media sessions. */
public class MediaListener extends NotificationListenerService {
    private static MediaListener instance;

    @Override public void onListenerConnected() { instance = this; }
    @Override public void onListenerDisconnected() { instance = null; }

    static boolean connected() { return instance != null; }

    static List<Row> rows() {
        List<Row> out = new ArrayList<>();
        MediaListener self = instance;
        if (self == null) return out;
        StatusBarNotification[] all;
        try { all = self.getActiveNotifications(); } catch (Exception e) { return out; }
        if (all == null) return out;
        Arrays.sort(all, Collections.reverseOrder((a, b) -> Long.compare(a.getPostTime(), b.getPostTime())));
        for (StatusBarNotification n : all) {
            Notification note = n.getNotification();
            if ((note.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
            Bundle extras = note.extras;
            CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
            // the media card already shows players
            if (title == null || extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) continue;
            String app = n.getPackageName();
            try {
                app = self.getPackageManager().getApplicationLabel(self.getPackageManager().getApplicationInfo(app, 0)).toString();
            } catch (Exception ignored) { }
            String key = n.getKey();
            Runnable dismiss = n.isClearable() ? () -> { if (instance != null) instance.cancelNotification(key); } : null;
            out.add(new Row(app + " \u00b7 " + title, text == null ? "" : text.toString(), false, () -> self.open(note, dismiss), dismiss));
            if (out.size() == 40) break;
        }
        return out;
    }

    private boolean open(Notification note, Runnable dismiss) {
        PendingIntent intent = note.contentIntent;
        if (intent == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                intent.send(this, 0, null, null, null, null, options.toBundle());
            } else {
                intent.send();
            }
            if ((note.flags & Notification.FLAG_AUTO_CANCEL) != 0 && dismiss != null) dismiss.run();
        } catch (PendingIntent.CanceledException e) { return false; }
        return true;
    }

    static void clearAll() {
        if (instance != null) instance.cancelAllNotifications();
    }
}
