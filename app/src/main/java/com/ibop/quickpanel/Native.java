package com.ibop.quickpanel;

import java.nio.ByteBuffer;

/** Bindings to the Rust panel (core/src/jni_api.rs). */
final class Native {
    static { System.loadLibrary("panelcore"); }
    static native long create(byte[] font);
    static native void destroy(long h);
    static native void state(long h, int mask, float brightness, boolean playing, boolean dark, int accent, boolean snap);
    static native void text(long h, int index, String value);
    static native int touch(long h, int kind, float x, float y);
    static native int longPress(long h);
    static native float brightness(long h);
    static native float height(long h);
    static native boolean render(long h, ByteBuffer rgba, int width, int height, float dt);
}
