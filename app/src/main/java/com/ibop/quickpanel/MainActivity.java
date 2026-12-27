package com.ibop.quickpanel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.*;
import rikka.shizuku.Shizuku;

/** Setup and settings, plus a preview that works before any permission is given. */
public class MainActivity extends Activity implements PanelView.Host {
    private boolean previewing;
    private boolean dark;
    private int accent, mark, ink, dim, card, back;
    private float density;
    private LinearLayout page;
    private ScrollView scroll;
    private int shownDone;
    private boolean resumed;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (getActionBar() != null) getActionBar().hide();
        density = getResources().getDisplayMetrics().density;
        build(true);
    }

    @Override protected void onResume() {
        super.onResume();
        // returning from a settings screen: update the ticks
        if (resumed && !previewing) build(false);
        resumed = true;
    }

    private int dp(float v) { return Math.round(v * density); }
    private SharedPreferences prefs() { return getSharedPreferences("panel", MODE_PRIVATE); }

    private void colours() {
        dark = Looks.dark(this);
        accent = prefs().getInt("accent", 0);
        if (accent == 0) {
            accent = Build.VERSION.SDK_INT >= 31
                ? getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600)
                : dark ? 0xffcfbdfe : 0xff5e4b96;
        }
        accent |= 0xff000000;
        ink = dark ? 0xfff3eefa : 0xff1f1a26;
        dim = dark ? 0xaaf3eefa : 0xaa1f1a26;
        card = dark ? 0xff221d2b : 0xffffffff;
        back = dark ? 0xff121016 : 0xfff1eaf5;
        // a very pale accent would vanish on the light screen
        mark = !dark && luminance(accent) > 0.8 ? ink : accent;
    }

    private static double luminance(int c) {
        return 0.2126 * Math.pow(Color.red(c) / 255.0, 2.2) + 0.7152 * Math.pow(Color.green(c) / 255.0, 2.2)
            + 0.0722 * Math.pow(Color.blue(c) / 255.0, 2.2);
    }

    private int onMark() { return luminance(mark) > 0.36 ? 0xff1f1a26 : 0xffffffff; }

    private GradientDrawable shape(int colour, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(dp(radius));
        return d;
    }

    /** Ripples and sinks slightly while pressed. */
    private void pressable(View v, GradientDrawable background, Runnable action) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888), background, null));
        v.setClickable(true);
        v.setOnClickListener(x -> action.run());
        v.setOnTouchListener((x, e) -> {
            boolean down = e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN;
            boolean up = e.getActionMasked() == android.view.MotionEvent.ACTION_UP || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL;
            if (down || up) x.animate().scaleX(down ? 0.96f : 1).scaleY(down ? 0.96f : 1).setDuration(down ? 90 : 260)
                .setInterpolator(down ? new android.view.animation.DecelerateInterpolator() : new OvershootInterpolator(3)).start();
            return false;
        });
    }

    private TextView text(String value, float size, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private <V extends View> V add(ViewGroup parent, V child, int width, int height, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = dp(top);
        parent.addView(child, p);
        return child;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private boolean listed(String setting) {
        String value = Settings.Secure.getString(getContentResolver(), setting);
        return value != null && value.contains(getPackageName() + "/");
    }

    private boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    private void build(boolean animate) {
        previewing = false;
        colours();
        int keep = scroll == null ? 0 : scroll.getScrollY();
        page = column();
        // a comfortable column in the middle of wide screens
        int side = Math.max(dp(18), (getResources().getDisplayMetrics().widthPixels - dp(600)) / 2);
        page.setPadding(side, dp(20), side, dp(32));

        boolean[] done = {
            listed(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            Settings.System.canWrite(this),
            getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted(),
            listed("enabled_notification_listeners"),
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
                && (Build.VERSION.SDK_INT < 31 || granted(Manifest.permission.BLUETOOTH_CONNECT)),
        };
        int count = 0;
        for (boolean d : done) if (d) count++;
        hero(count, done.length, animate);
        shownDone = count;

        section("SET UP");
        step(1, "Turn on the panel", "Accessibility service: swipe down from the top to open it", done[0],
            () -> open(Settings.ACTION_ACCESSIBILITY_SETTINGS, false));
        step(2, "Brightness and rotation", "Allow changing system settings", done[1],
            () -> open(Settings.ACTION_MANAGE_WRITE_SETTINGS, true));
        step(3, "Do Not Disturb", "Allow switching it on and off", done[2],
            () -> open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false));
        step(4, "Notifications and music", "Show them in the panel and as popups", done[3],
            () -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, false));
        step(5, "Wi-Fi names and Bluetooth", "Android asks for location to show network names", done[4], () -> {
            java.util.List<String> wanted = new java.util.ArrayList<>();
            wanted.add(Manifest.permission.ACCESS_FINE_LOCATION);
            wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            if (Build.VERSION.SDK_INT >= 31) wanted.add(Manifest.permission.BLUETOOTH_CONNECT);
            requestPermissions(wanted.toArray(new String[0]), 2);
        });

        section("MAKE IT YOURS");
        choice("Theme", null, new String[]{"Follow phone", "Light", "Dark"}, prefs().getInt("theme", 0),
            i -> prefs().edit().putInt("theme", i).apply());
        accents();
        panelStyle();
        if (prefs().getInt("mode", 0) != 2) swipeArea();

        section("PHONE SETTINGS");
        toggle("Material settings", "Your phone's Settings, redrawn in your colours. Tap Original to see theirs", "mirror", true);
        step(0, "Try it", "Opens your phone's Settings", false, () -> open(Settings.ACTION_SETTINGS, false));

        section("LOCK SCREEN");
        lockOptions();

        section("RECENT APPS");
        recentApps();

        section("POPUPS AND STATUS BAR");
        popups();
        statusBar();

        section("HELP");
        step(0, "Switch greyed out?", "Open app info, tap the three dots, then Allow restricted settings", false,
            () -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true));
        step(0, "Shizuku", "Optional. Flips more switches without opening system settings", false, () -> {
            if (!Shizuku.pingBinder()) Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_LONG).show();
            else Shizuku.requestPermission(1);
        });

        scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(back);
        scroll.addView(page);
        setContentView(scroll);
        getWindow().setStatusBarColor(back);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        if (animate) {
            for (int i = 0; i < page.getChildCount(); i++) {
                View v = page.getChildAt(i);
                v.setAlpha(0);
                v.setTranslationY(dp(36));
                v.animate().alpha(1).translationY(0).setStartDelay(45L * i).setDuration(460)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
            }
        } else {
            scroll.post(() -> scroll.scrollTo(0, keep));
        }
    }

    private void hero(int count, int of, boolean animate) {
        LinearLayout hero = column();
        hero.setPadding(dp(22), dp(24), dp(22), dp(22));
        int deep = Color.rgb(Color.red(accent) / 3, Color.green(accent) / 3, Color.blue(accent) / 3);
        int mid = Color.rgb(Color.red(accent) * 2 / 3, Color.green(accent) * 2 / 3, Color.blue(accent) * 2 / 3);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{deep, mid});
        g.setCornerRadius(dp(30));
        hero.setBackground(g);
        add(hero, text("Quick Panel", 30, Color.WHITE, true), -1, -2, 0);
        add(hero, text(count == of ? "Everything is ready. Swipe down from the top." : count + " of " + of + " steps done", 14, 0xddffffff, false), -1, -2, 2);
        ProgressBar bar = add(hero, new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal), -1, dp(8), 14);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x66ffffff));
        bar.setProgress((animate ? 0 : shownDone) * 1000 / of);
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofInt(bar, "progress", count * 1000 / of);
        a.setStartDelay(animate ? 250 : 0);
        a.setDuration(700);
        a.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        a.start();
        boolean split = prefs().getInt("mode", 0) == 2;
        LinearLayout buttons = add(hero, new LinearLayout(this), -1, -2, 18);
        String[] names = split ? new String[]{"Notifications", "Options"} : new String[]{"Preview the panel"};
        for (int i = 0; i < names.length; i++) {
            int which = split ? i + 1 : 0;
            TextView preview = text(names[i], 15, 0xff1f1a26, true);
            preview.setGravity(Gravity.CENTER);
            pressable(preview, shape(Color.WHITE, 25), () -> preview(which));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(50), 1);
            p.leftMargin = i == 0 ? 0 : dp(8);
            buttons.addView(preview, p);
        }
        add(page, hero, -1, -2, 0);
    }

    private void section(String name) {
        TextView t = add(page, text(name, 12, mark, true), -1, -2, 24);
        t.setPadding(dp(8), 0, 0, 0);
        t.setLetterSpacing(0.1f);
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        return r;
    }

    private LinearLayout words(LinearLayout row, String title, String sub) {
        LinearLayout words = column();
        words.addView(text(title, 16, ink, true));
        words.addView(text(sub, 13, dim, false));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = row.getChildCount() > 0 ? dp(14) : 0;
        row.addView(words, p);
        return words;
    }

    /** number 0 is a help entry rather than a step. */
    private void step(int number, String title, String sub, boolean done, Runnable action) {
        LinearLayout row = row();
        TextView badge = text(done ? "\u2713" : number == 0 ? "?" : String.valueOf(number), 15, done ? onMark() : ink, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(shape(done ? mark : dark ? 0x22ffffff : 0x14000000, 19));
        row.addView(badge, new LinearLayout.LayoutParams(dp(38), dp(38)));
        words(row, title, sub);
        row.addView(text("\u203a", 24, dim, false));
        pressable(row, shape(card, 22), action);
        add(page, row, -1, -2, 8);
    }

    private void accents() {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        box.setBackground(shape(card, 22));
        box.addView(text("Accent colour", 16, ink, true));
        LinearLayout swatches = add(box, new LinearLayout(this), -1, -2, 12);
        int saved = prefs().getInt("accent", 0);
        int[] colours = {0, 0xffffffff, 0xff5e4b96, 0xffd60000, 0xff1565c0, 0xff2e7d32, 0xffe65100, 0xffc2185b};
        for (int i = 0; i <= colours.length; i++) {
            boolean custom = i == colours.length;
            int colour = custom ? 0 : colours[i];
            boolean chosen = !custom && colour == saved;
            if (custom) {
                chosen = saved != 0;
                for (int c : colours) chosen &= c != saved;
            }
            FrameLayout cell = new FrameLayout(this);
            TextView dot = text(chosen ? "\u2713" : custom ? "+" : i == 0 ? "A" : "", 14, colour == 0xffffffff ? 0xff1f1a26 : Color.WHITE, true);
            dot.setGravity(Gravity.CENTER);
            GradientDrawable fill = shape(colour != 0 ? colour : 0xff77717f, 17);
            if (colour == 0xffffffff) fill.setStroke(dp(1), 0xff99949f);
            cell.addView(dot, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
            pressable(dot, fill, custom ? this::typeAccent : () -> saveAccent(colour));
            swatches.addView(cell, new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        add(box, text("A follows your wallpaper, + takes any hex code", 12, dim, false), -1, -2, 8);
        add(page, box, -1, -2, 8);
    }

    private void preview(int which) {
        previewing = true;
        PanelView view = new PanelView(this, this, which);
        view.setProgress(0);
        setContentView(view);
        view.slideTo(1, null);
    }

    /** A card with a title and a row of choices, one of them selected. */
    private void choice(String title, String note, String[] names, int selected, java.util.function.IntConsumer picked) {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        box.setBackground(shape(card, 22));
        box.addView(text(title, 16, ink, true));
        LinearLayout pills = add(box, new LinearLayout(this), -1, -2, 10);
        for (int i = 0; i < names.length; i++) {
            boolean on = i == selected;
            TextView pill = text(names[i], 13, on ? onMark() : ink, true);
            pill.setGravity(Gravity.CENTER);
            int value = i;
            pressable(pill, shape(on ? mark : dark ? 0x22ffffff : 0x14000000, 21), () -> {
                picked.accept(value);
                build(false);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1);
            p.leftMargin = i == 0 ? 0 : dp(8);
            pills.addView(pill, p);
        }
        if (note != null) add(box, text(note, 12, dim, false), -1, -2, 8);
        add(page, box, -1, -2, 8);
    }

    private void panelStyle() {
        int mode = prefs().getInt("mode", 0);
        String[] notes = {
            "Opens part way. Pull further for full screen.",
            "Always opens full screen.",
            "Full screen, with notifications and options on their own screens.",
        };
        choice("Panel style", notes[mode], new String[]{"Sheet", "Full screen", "Split"}, mode,
            i -> prefs().edit().putInt("mode", i).apply());
        if (mode == 2) {
            boolean left = prefs().getBoolean("notifications_left", true);
            choice("Notifications open from", "Options open from the other side of the top edge.",
                new String[]{"Left side", "Right side"}, left ? 0 : 1,
                i -> prefs().edit().putBoolean("notifications_left", i == 0).apply());
        }
    }

    private void swipeArea() {
        choice("Swipe down area", null, new String[]{"Whole top edge", "Right half only"},
            prefs().getBoolean("right_only", false) ? 1 : 0, i -> prefs().edit().putBoolean("right_only", i == 1).apply());
    }

    private void toggle(String title, String sub, String key, boolean fallback) {
        LinearLayout row = row();
        row.setBackground(shape(card, 22));
        words(row, title, sub);
        Switch toggle = new Switch(this);
        toggle.setChecked(prefs().getBoolean(key, fallback));
        toggle.setOnCheckedChangeListener((b, on) -> prefs().edit().putBoolean(key, on).apply());
        row.addView(toggle);
        add(page, row, -1, -2, 8);
    }

    private void lockOptions() {
        toggle("Pixel lock screen", "Shown over your phone's own, which still checks your PIN", "lockscreen", true);
        toggle("Panel on the lock screen", "Swipe down for controls, without notifications", "lock_panel", true);
        toggle("Show notification text", "Off shows only which app it is", "lock_text", false);
        choice("Clock", null, new String[]{"Thin", "Bold"}, prefs().getInt("clock", 0), i -> prefs().edit().putInt("clock", i).apply());
        choice("Background", null, new String[]{"Dawn", "Red", "Photo", "Wallpaper"}, prefs().getInt("wall", 3), i -> {
            prefs().edit().putInt("wall", i).apply();
            if (i == 2) {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 7);
            }
        });
        float[] spot = LockScreen.sensor(this);
        String found = !LockScreen.hasFingerprint(this) ? "This phone reports no fingerprint reader."
            : spot != null ? "An icon ring is drawn around your reader."
            : "No reader found under the screen, so the lock screen just says how to unlock.";
        choice("Fingerprint reader", found, new String[]{"Detect", "On screen", "Elsewhere"}, prefs().getInt("fp", 0), i -> {
            prefs().edit().putInt("fp", i).apply();
            if (i == 1) pickSpot();
        });
        toggle("Our PIN pad", "Passes each key to your phone's pad, which still checks the PIN", "our_pin", true);
        toggle("Face unlock", "Only if your phone unlocks with your face", "face_on", false);
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            step(0, "Allow wallpaper", "Android needs storage access to show your wallpaper behind recents and the lock screen", false,
                () -> requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 3));
        }
        step(0, "Try the lock screen", "Swipe up to leave it", false, () -> {
            if (PanelService.on()) PanelService.previewLock();
            else Toast.makeText(this, "Turn on the panel first (step 1)", Toast.LENGTH_SHORT).show();
        });
    }

    /** A blank full screen: the next touch is where the reader is. */
    private void pickSpot() {
        previewing = true;
        page.post(() -> {
            TextView blank = text("Touch the middle of your fingerprint reader", 16, Color.WHITE, true);
            blank.setGravity(Gravity.CENTER);
            blank.setBackgroundColor(Color.BLACK);
            blank.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    android.util.DisplayMetrics d = LockScreen.screen(this);
                    prefs().edit().putFloat("fp_x", e.getRawX() / d.widthPixels).putFloat("fp_y", e.getRawY() / d.heightPixels).apply();
                    build(false);
                }
                return true;
            });
            setContentView(blank);
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 7 || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
                android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
            o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 2000);
            o.inJustDecodeBounds = false;
            android.graphics.Bitmap picture;
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
                picture = android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
            try (java.io.OutputStream out = openFileOutput("lock.jpg", MODE_PRIVATE)) {
                picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not read that picture", Toast.LENGTH_LONG).show();
        }
    }

    private void recentApps() {
        toggle("Replace system recents", "Opens this one when your phone's own recents appears", "replace_recents", true);
        choice("Recents button", "For phones with three buttons: pick the side the recents button is on, and ours takes over from it.",
            new String[]{"Leave it", "Left", "Right"}, prefs().getInt("nav_recents", 0), i -> prefs().edit().putInt("nav_recents", i).apply());
        if (Build.VERSION.SDK_INT < 30) {
            step(0, Capture.projection != null ? "App previews are allowed" : "Allow app previews",
                "Android asks to capture the screen. Needed again after a restart", false,
                () -> startActivity(new Intent(this, CaptureActivity.class)));
        }
        choice("Edge handle", "Swipe the small tab inwards for recent apps. The panel also has a button.",
            new String[]{"Off", "Right", "Left"}, prefs().getInt("handle", 1), i -> prefs().edit().putInt("handle", i).apply());
        {
            LinearLayout row = row();
            row.setBackground(shape(card, 22));
            words(row, "App previews", "Small pictures, kept in memory only");
            Switch toggle = new Switch(this);
            toggle.setChecked(prefs().getBoolean("previews", true));
            toggle.setOnCheckedChangeListener((b, on) -> {
                prefs().edit().putBoolean("previews", on).apply();
                if (!on) Recents.previews.evictAll();
            });
            row.addView(toggle);
            add(page, row, -1, -2, 8);
        }
    }

    private void statusBar() {
        LinearLayout row = row();
        row.setBackground(shape(card, 22));
        words(row, "Custom status bar", "Drawn over the system one; steps aside for full screen apps");
        Switch toggle = new Switch(this);
        toggle.setChecked(prefs().getBoolean("statusbar", false));
        toggle.setOnCheckedChangeListener((b, on) -> prefs().edit().putBoolean("statusbar", on).apply());
        row.addView(toggle);
        add(page, row, -1, -2, 8);
    }

    private void popups() {
        LinearLayout row = row();
        row.setBackground(shape(card, 22));
        words(row, "Notification popups", "Floating cards for new notifications");
        Switch toggle = new Switch(this);
        toggle.setChecked(prefs().getBoolean("popups", true));
        toggle.setOnCheckedChangeListener((b, on) -> {
            prefs().edit().putBoolean("popups", on).apply();
            // never leave the phone with no popups at all
            if (!on && SystemPopups.hidden(this)) hideSystemPopups(false);
        });
        row.addView(toggle);
        add(page, row, -1, -2, 8);

        choice("Popup style", "Attached joins the top and sides and covers Android's own banner. "
            + "Floating suits you once Android's are hidden.", new String[]{"Attached", "Floating"},
            prefs().getInt("popup_style", 0), i -> prefs().edit().putInt("popup_style", i).apply());

        LinearLayout system = row();
        system.setBackground(shape(card, 22));
        words(system, "Hide Android's own popups", "Stops double banners. Needs a one-time permission");
        Switch hide = new Switch(this);
        hide.setChecked(SystemPopups.hidden(this));
        hide.setOnCheckedChangeListener((b, on) -> hideSystemPopups(on));
        system.addView(hide);
        add(page, system, -1, -2, 8);

        TextView test = add(page, text("Show a test popup", 14, ink, true), -1, dp(48), 8);
        test.setGravity(Gravity.CENTER);
        pressable(test, shape(card, 24), () -> {
            if (!PanelService.on()) {
                Toast.makeText(this, "Turn on the panel first (step 1)", Toast.LENGTH_SHORT).show();
                return;
            }
            Row sample = new Row("test");
            sample.app = "Quick Panel";
            sample.time = "now";
            sample.title = "This is a popup";
            sample.text = "Pull it down to open it out, swipe it sideways to dismiss it, or flick it up to hide it.";
            sample.lines = Painter.countLines(sample.text);
            sample.icon = Images.from(this, getApplicationInfo().loadIcon(getPackageManager()), 72);
            sample.dismiss = () -> { };
            sample.tap = () -> false;
            PanelService.popup(sample);
        });
    }

    private void hideSystemPopups(boolean hide) {
        if (hide && !prefs().getBoolean("popups", true)) {
            Toast.makeText(this, "Turn on Notification popups first", Toast.LENGTH_SHORT).show();
        } else if (!SystemPopups.setHidden(this, hide)) {
            explainPermission();
        }
        // Shizuku runs the command a moment later
        page.postDelayed(() -> { if (!previewing) build(false); }, 700);
    }

    private void explainPermission() {
        String command = "adb shell pm grant " + getPackageName() + " android.permission.WRITE_SECURE_SETTINGS";
        new AlertDialog.Builder(this).setTitle("One-time permission")
            .setMessage("Android only lets this be changed with a special permission. Give it once, either way:\n\n"
                + "1. Start the Shizuku app, tap Shizuku under Help here, then flip this switch again.\n\n"
                + "2. From a computer with USB debugging on, run:\n" + command + "\n\n"
                + "On Oppo, Realme and OnePlus you may first need to switch on \"Disable permission monitoring\" in Developer options.")
            .setPositiveButton("Copy command", (d, w) -> {
                getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("adb", command));
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Close", null).show();
    }

    private void typeAccent() {
        EditText input = new EditText(this);
        input.setHint("#FF6600");
        input.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Hex colour").setView(input)
            .setPositiveButton("Save", (dialog, which) -> {
                String hex = input.getText().toString().trim().replace("#", "");
                if (hex.matches("[0-9a-fA-F]{6}")) saveAccent(Color.parseColor("#" + hex));
                else Toast.makeText(this, "Use six characters, such as #FF6600", Toast.LENGTH_LONG).show();
            })
            .setNegativeButton("Cancel", null).show();
    }

    private void saveAccent(int colour) {
        prefs().edit().putInt("accent", colour).apply();
        build(false);
    }

    private void open(String action, boolean forThisApp) {
        Intent i = new Intent(action);
        if (forThisApp) i.setData(Uri.parse("package:" + getPackageName()));
        try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) { build(false); }

    @Override public void close() {
        // the preview's own slide-out is skipped: the screen behind is this one
        build(true);
    }
    @Override public void power() { Toast.makeText(this, "Power menu works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }
    @Override public void recents() {
        if (PanelService.on()) PanelService.showRecents();
        else Toast.makeText(this, "Turn on the panel first (step 1)", Toast.LENGTH_SHORT).show();
    }
    @Override public void lock() { Toast.makeText(this, "Lock works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }
    @Override public void screenshot() { Toast.makeText(this, "Screenshot works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }

    @Override public void onBackPressed() {
        if (previewing) build(true); else super.onBackPressed();
    }
}
