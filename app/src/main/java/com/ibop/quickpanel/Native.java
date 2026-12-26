package com.ibop.quickpanel;

import java.nio.ByteBuffer;

/** Bindings to the Rust panel (core/src/jni_api.rs). */
final class Native {
    static { System.loadLibrary("panelcore"); }
    static native long create(byte[] font);
    static native void destroy(long h);
    static native void state(long h, int mask, float brightness, float volume, boolean playing, boolean media, boolean dark, int accent, float maxHeight, boolean snap);
    static native void text(long h, int index, String value);
    static native void detail(long h, int kind, boolean on);
    static native void rows(long h, int list, int count, long highlight);
    static native int touch(long h, int kind, float x, float y);
    static native int longPress(long h);
    static native float get(long h, int which);
    static native float[] layout(long h);
    static native boolean render(long h, ByteBuffer rgba, int width, int height, float dt);
}
