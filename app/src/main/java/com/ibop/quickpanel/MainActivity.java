package com.ibop.quickpanel;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.content.Intent;
import android.content.SharedPreferences;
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
        help.setText("After step 2, swipe down from the top of the screen to open the panel instead of the system one.\n\nIf the switch in step 2 is greyed out, use step 1 first: tap the three dots, then Allow restricted settings.");
        help.setTextSize(16);
        setup.addView(help);
        button("Preview the panel", () -> { previewing = true; setContentView(new PanelView(this, this)); });
        button("1. App info (restricted settings)", () -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true));
        button("2. Turn on the Accessibility service", () -> open(Settings.ACTION_ACCESSIBILITY_SETTINGS, false));
        button("3. Allow brightness and rotation", () -> open(Settings.ACTION_MANAGE_WRITE_SETTINGS, true));
        button("4. Allow Do Not Disturb", () -> open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, false));
        button("5. Allow notifications and media", () -> open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, false));
        button("6. Allow Shizuku (optional, direct toggles)", () -> {
            if (!Shizuku.pingBinder()) Toast.makeText(this, "Start Shizuku first", Toast.LENGTH_LONG).show();
            else Shizuku.requestPermission(1);
        });
        button("7. Allow Wi-Fi names and Bluetooth devices", () -> {
            java.util.List<String> wanted = new java.util.ArrayList<>();
            wanted.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
            wanted.add(android.Manifest.permission.ACCESS_COARSE_LOCATION);
            if (android.os.Build.VERSION.SDK_INT >= 31) wanted.add(android.Manifest.permission.BLUETOOTH_CONNECT);
            requestPermissions(wanted.toArray(new String[0]), 2);
        });
        button("Accent colour", this::pickAccent);
        button("Swipe area", this::pickArea);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(setup);
        setContentView(scroll);
    }

    private void pickArea() {
        SharedPreferences prefs = getSharedPreferences("panel", MODE_PRIVATE);
        String[] names = {"Whole top edge (replaces system panel)", "Right half only (left opens notifications)"};
        new AlertDialog.Builder(this).setTitle("Swipe area")
            .setSingleChoiceItems(names, prefs.getBoolean("right_only", false) ? 1 : 0, (dialog, i) -> {
                prefs.edit().putBoolean("right_only", i == 1).apply();
                dialog.dismiss();
            }).show();
    }

    private void pickAccent() {
        String[] names = {"Automatic (wallpaper)", "Lilac", "Red", "Blue", "Green", "Orange", "Pink", "Custom hex code"};
        String[] values = {null, "#5E4B96", "#D60000", "#1565C0", "#2E7D32", "#E65100", "#C2185B"};
        new AlertDialog.Builder(this).setTitle("Accent colour").setItems(names, (dialog, i) -> {
            if (i == names.length - 1) typeAccent();
            else saveAccent(values[i] == null ? 0 : Color.parseColor(values[i]));
        }).show();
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
        getSharedPreferences("panel", MODE_PRIVATE).edit().putInt("accent", colour).apply();
        Toast.makeText(this, "Accent saved. Reopen the panel to see it.", Toast.LENGTH_SHORT).show();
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
    @Override public void lock() { Toast.makeText(this, "Lock works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }
    @Override public void screenshot() { Toast.makeText(this, "Screenshot works from the swipe-down panel", Toast.LENGTH_SHORT).show(); }

    @Override public void onBackPressed() {
        if (previewing) showSetup(); else super.onBackPressed();
    }
}
