package com.ibop.quickpanel;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.Toast;

/** Asks once for permission to see the screen, for the recent apps previews. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved == null) {
            startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 1);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result == RESULT_OK && data != null) {
            Capture.projection = getSystemService(MediaProjectionManager.class).getMediaProjection(result, data);
            Toast.makeText(this, "Previews are on. Apps you open now get one.", Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
