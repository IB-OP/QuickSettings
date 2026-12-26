package com.ibop.quickpanel;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

/** Asks for a Wi-Fi password, then connects. */
public class PasswordActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String ssid = getIntent().getStringExtra("ssid");
        String type = getIntent().getStringExtra("type");
        if (ssid == null || !("wpa2".equals(type) || "wpa3".equals(type))) { finish(); return; }
        EditText input = new EditText(this);
        input.setHint("Password");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle(ssid).setView(input)
            .setPositiveButton("Connect", (d, w) -> {
                String password = input.getText().toString();
                boolean sent = "wpa2".equals(type) && Controls.connect(this, ssid, password);
                if (!sent) sent = Controls.shell("cmd wifi connect-network " + Controls.quote(ssid) + " " + type + " "
                    + Controls.quote(password));
                Toast.makeText(this, sent ? "Connecting to " + ssid : "Could not connect. Use Wi-Fi settings.", Toast.LENGTH_SHORT).show();
                finish();
            })
            .setNegativeButton("Cancel", (d, w) -> finish())
            .setOnCancelListener(d -> finish())
            .show();
    }
}
