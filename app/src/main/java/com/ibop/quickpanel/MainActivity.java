package com.ibop.quickpanel;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import rikka.shizuku.Shizuku;

/** Setup screen, plus a preview that works before any permission is given. */
public class MainActivity extends Activity implements PanelView.Host {
    private LinearLayout setup;
    private boolean previewing;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        showSetup();
    }

    private void showSetup() {
        previewing = false;
        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        setup.setPadding(pad, pad * 2, pad, pad);
        TextView help = new TextView(this);
        help.setText("After step 2, swipe down from the top right edge.\n\nIf the switch in step 2 is greyed out, use step 1 first: tap the three dots, then Allow restricted settings.");
        help.setTextSize(16);
        setup.addView(help);
        button("Preview the panel", () -> { previewing = true; setContentView(new PanelView(this, this, false)); });
        button("1. App info (restricted settings)", () -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true));
        button("2. Turn on the Accessibility service", () -> open(Settings.ACTION_ACCESSIBILITY_SETTINGS, false));
        button("3. Allow brightness and rotation", () -> open(Settings.ACTION_MANAGE_WRITE_SETTINGS, true));
        button("4. Allow Do Not Disturb", () -> open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false));
        button("5. Allow media controls", () -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, false));
        button("6. Allow Shizuku (optional, direct toggles)", () -> {
            if (!Shizuku.pingBinder()) Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_LONG).show();
            else Shizuku.requestPermission(1);
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(setup);
        setContentView(scroll);
    }

    private void button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        setup.addView(b);
    }

    private void open(String action, boolean forThisApp) {
        Intent i = new Intent(action);
        if (forThisApp) i.setData(Uri.parse("package:" + getPackageName()));
        try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    @Override public void close() { showSetup(); }
    @Override public void power() { Toast.makeText(this, "Power menu works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }
    @Override public void screenshot() { Toast.makeText(this, "Screenshot works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }

    @Override public void onBackPressed() {
        if (previewing) showSetup(); else super.onBackPressed();
    }
}
