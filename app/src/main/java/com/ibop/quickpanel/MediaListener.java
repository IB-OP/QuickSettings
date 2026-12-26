package com.ibop.quickpanel;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Notification access: supplies the notification cards and popups, and lets the panel see media sessions. */
public class MediaListener extends NotificationListenerService {
    private static volatile MediaListener instance;
    /** Run on the main thread whenever the notifications change. */
    static Runnable changed, statusChanged;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> alerted = new HashSet<>();
    private final Map<String, Bitmap> appIcons = new HashMap<>();
    private final Map<String, Cached> cache = new HashMap<>();

    private static final class Cached {
        final long when;
        final Row row;
        Cached(long when, Row row) { this.when = when; this.row = row; }
    }

    @Override public void onListenerConnected() { instance = this; notifyChanged(); }
    @Override public void onListenerDisconnected() { instance = null; }

    static boolean connected() { return instance != null; }

    private void notifyChanged() {
        if (changed != null) main.post(changed);
        if (statusChanged != null) main.post(statusChanged);
    }

    @Override public void onNotificationRemoved(StatusBarNotification n) {
        alerted.remove(n.getKey());
        PanelService.popupGone(n.getKey());
        notifyChanged();
    }

    @Override public void onNotificationPosted(StatusBarNotification n, RankingMap ranking) {
        notifyChanged();
        Notification note = n.getNotification();
        boolean again = !alerted.add(n.getKey());
        if (again && (note.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) return;
        // pop up only what Android itself would pop up. Calls and alarms stay with the system,
        // unless its banners are switched off, when ours has to stand in
        boolean ringing = Notification.CATEGORY_CALL.equals(note.category) || Notification.CATEGORY_ALARM.equals(note.category);
        boolean standIn = ringing && SystemPopups.hidden(this);
        if ((note.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || getPackageName().equals(n.getPackageName())) return;
        if (!standIn && (ringing || (note.flags & Notification.FLAG_ONGOING_EVENT) != 0)) return;
        Ranking rank = new Ranking();
        if (!ranking.getRanking(n.getKey(), rank)) return;
        if (rank.getImportance() < NotificationManager.IMPORTANCE_HIGH || !rank.matchesInterruptionFilter()) return;
        Row row = row(n);
        if (row != null) {
            row.ringing = standIn;
            PanelService.popup(row);
        }
    }

    /** Newest first. Safe to call from a background thread. */
    static List<Row> rows() {
        List<Row> out = new ArrayList<>();
        MediaListener self = instance;
        if (self == null) return out;
        StatusBarNotification[] all;
        try { all = self.getActiveNotifications(); } catch (Exception e) { return out; }
        if (all == null) return out;
        Arrays.sort(all, Collections.reverseOrder((a, b) -> Long.compare(a.getPostTime(), b.getPostTime())));
        Set<String> withChildren = new HashSet<>();
        for (StatusBarNotification n : all) {
            if (!summary(n)) withChildren.add(n.getGroupKey());
        }
        for (StatusBarNotification n : all) {
            // a group's heading is only worth showing when nothing else in the group is left
            if (summary(n) && withChildren.contains(n.getGroupKey())) continue;
            Row row = self.row(n);
            if (row != null) out.add(row);
            if (out.size() == 40) break;
        }
        return out;
    }

    private static String string(Bundle extras, String key) {
        CharSequence s = extras.getCharSequence(key);
        return s == null ? "" : s.toString();
    }

    private static String age(long posted) {
        long minutes = (System.currentTimeMillis() - posted) / 60000;
        if (minutes < 1) return "now";
        if (minutes < 60) return minutes + "m";
        return minutes < 24 * 60 ? minutes / 60 + "h" : minutes / (24 * 60) + "d";
    }

    /** The full text: long text, inbox lines or chat messages, whichever the app supplied. */
    private static String body(Bundle extras) {
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages != null && messages.length > 0) {
            StringBuilder out = new StringBuilder();
            for (int i = Math.max(0, messages.length - 6); i < messages.length; i++) {
                if (!(messages[i] instanceof Bundle)) continue;
                Bundle m = (Bundle) messages[i];
                CharSequence text = m.getCharSequence("text"), sender = m.getCharSequence("sender");
                if (text == null) continue;
                if (out.length() > 0) out.append('\n');
                if (sender != null && messages.length > 1) out.append(sender).append(": ");
                out.append(text);
            }
            if (out.length() > 0) return out.toString();
        }
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null && lines.length > 0) return android.text.TextUtils.join("\n", lines);
        String big = string(extras, Notification.EXTRA_BIG_TEXT);
        return big.isEmpty() ? string(extras, Notification.EXTRA_TEXT) : big;
    }

    private synchronized Row row(StatusBarNotification n) {
        Cached old = cache.get(n.getKey());
        if (old != null && old.when == n.getPostTime()) {
            old.row.time = age(n.getPostTime());
            return old.row;
        }
        Notification note = n.getNotification();
        Bundle extras = note.extras;
        String title = string(extras, Notification.EXTRA_TITLE);
        // the media card already shows players
        if (title.isEmpty() || extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return null;
        String key = n.getKey(), pkg = n.getPackageName();
        Row row = new Row(key);
        row.title = title;
        row.text = body(extras);
        row.lines = Painter.countLines(row.text);
        row.time = age(n.getPostTime());
        row.app = pkg;
        try {
            row.app = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
            row.icon = appIcons.get(pkg);
            if (row.icon == null) {
                row.icon = Images.from(this, getPackageManager().getApplicationIcon(pkg), 72);
                appIcons.put(pkg, row.icon);
            }
        } catch (Exception ignored) { }

        row.picture = Images.from(this, extras.get(Notification.EXTRA_PICTURE), 720);
        if (row.picture == null && Build.VERSION.SDK_INT >= 31) {
            row.picture = Images.from(this, extras.get(Notification.EXTRA_PICTURE_ICON), 720);
        }
        // the avatar: a channel or sender picture
        if (row.picture != null) row.large = Images.from(this, extras.get(Notification.EXTRA_LARGE_ICON_BIG), 128);
        if (row.large == null) {
            Bitmap large = Images.from(this, note.getLargeIcon(), 480);
            // a wide one is a thumbnail, so give it the room of a picture
            if (large != null && row.picture == null && large.getWidth() > large.getHeight() * 1.3f) row.picture = large;
            row.large = large;
        }

        int max = extras.getInt(Notification.EXTRA_PROGRESS_MAX);
        if (max > 0 && !extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) {
            row.progress = extras.getInt(Notification.EXTRA_PROGRESS) * 100 / max;
        }

        row.dismiss = n.isClearable() ? () -> { if (instance != null) instance.dismiss(key); } : null;
        boolean autoCancel = (note.flags & Notification.FLAG_AUTO_CANCEL) != 0;
        row.tap = () -> {
            boolean sent = send(note.contentIntent);
            if (sent && autoCancel && instance != null) instance.dismiss(key);
            return sent;
        };

        if (note.actions != null) {
            List<String> names = new ArrayList<>();
            List<Row.Tap> taps = new ArrayList<>();
            for (Notification.Action a : note.actions) {
                if (a.title == null || names.size() == 3) continue;
                names.add(a.title.toString());
                if (a.getRemoteInputs() != null) {
                    // typing a reply needs the app itself
                    taps.add(row.tap);
                } else {
                    PendingIntent intent = a.actionIntent;
                    taps.add(() -> send(intent) && Build.VERSION.SDK_INT >= 31 && intent.isActivity());
                }
            }
            row.buttonNames = names.toArray(new String[0]);
            row.buttons = taps.toArray(new Row.Tap[0]);
        }
        cache.put(key, new Cached(n.getPostTime(), row));
        return row;
    }

    private boolean send(PendingIntent intent) {
        if (intent == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                intent.send(this, 0, null, null, null, null, options.toBundle());
            } else {
                intent.send();
            }
            return true;
        } catch (PendingIntent.CanceledException e) { return false; }
    }

    private static boolean summary(StatusBarNotification n) {
        return (n.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    /**
     * Cancels one notification. Apps that group theirs post an extra heading which owns the
     * status bar icon; once the last one under it goes, the heading has to go as well.
     */
    private void dismiss(String key) {
        try {
            StatusBarNotification[] all = getActiveNotifications();
            cancelNotification(key);
            String group = null;
            for (StatusBarNotification n : all) {
                if (n.getKey().equals(key)) group = n.getGroupKey();
            }
            if (group == null) return;
            for (StatusBarNotification n : all) {
                if (!n.getKey().equals(key) && group.equals(n.getGroupKey()) && !summary(n)) return;
            }
            for (StatusBarNotification n : all) {
                if (!n.getKey().equals(key) && group.equals(n.getGroupKey()) && n.isClearable()) cancelNotification(n.getKey());
            }
        } catch (Exception e) {
            android.util.Log.w("QuickPanel", "could not dismiss", e);
        }
    }

    /** Small icons for the custom status bar, one per app. */
    static List<android.graphics.drawable.Drawable> statusIcons() {
        List<android.graphics.drawable.Drawable> out = new ArrayList<>();
        MediaListener self = instance;
        if (self == null) return out;
        try {
            Set<String> apps = new HashSet<>();
            RankingMap ranking = self.getCurrentRanking();
            Ranking rank = new Ranking();
            for (StatusBarNotification n : self.getActiveNotifications()) {
                // silent ones have no icon in the real status bar either
                if (ranking.getRanking(n.getKey(), rank) && rank.getImportance() < NotificationManager.IMPORTANCE_LOW) continue;
                if (n.getNotification().getSmallIcon() == null || !apps.add(n.getPackageName())) continue;
                android.graphics.drawable.Drawable d = n.getNotification().getSmallIcon().loadDrawable(self);
                if (d != null) out.add(d.mutate());
                if (out.size() == 5) break;
            }
        } catch (Exception ignored) { }
        return out;
    }

    static void clearAll() {
        if (instance != null) instance.cancelAllNotifications();
    }
}
