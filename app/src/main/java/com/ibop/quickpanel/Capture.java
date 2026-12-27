package com.ibop.quickpanel;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import java.util.function.Consumer;

/** Screen pictures on Android 10 and older, where the accessibility service cannot take them. */
final class Capture {
    static MediaProjection projection;
    private static boolean busy;

    /** Gives one picture of the screen at half size, or null. Always calls back once. */
    static void grab(Context context, Consumer<Bitmap> then) {
        if (projection == null || busy) { then.accept(null); return; }
        busy = true;
        DisplayMetrics d = LockScreen.screen(context);
        int w = d.widthPixels / 2, h = d.heightPixels / 2;
        Handler handler = new Handler(Looper.getMainLooper());
        ImageReader reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        VirtualDisplay[] display = new VirtualDisplay[1];
        boolean[] finished = {false};
        Consumer<Bitmap> finish = picture -> {
            if (finished[0]) return;
            finished[0] = true;
            busy = false;
            if (display[0] != null) display[0].release();
            reader.close();
            then.accept(picture);
        };
        reader.setOnImageAvailableListener(r -> {
            if (finished[0]) return;
            try (Image image = r.acquireLatestImage()) {
                if (image == null) return;
                Image.Plane plane = image.getPlanes()[0];
                // rows may be padded beyond the width asked for
                int padded = plane.getRowStride() / plane.getPixelStride();
                Bitmap full = Bitmap.createBitmap(padded, h, Bitmap.Config.ARGB_8888);
                full.copyPixelsFromBuffer(plane.getBuffer());
                finish.accept(Bitmap.createBitmap(full, 0, 0, w, h));
            } catch (Exception e) {
                finish.accept(null);
            }
        }, handler);
        try {
            display[0] = projection.createVirtualDisplay("previews", w, h, d.densityDpi / 2,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
        } catch (Exception e) {
            projection = null;
            finish.accept(null);
            return;
        }
        handler.postDelayed(() -> finish.accept(null), 500);
    }
}
