package com.ibop.quickpanel;

/** The Rust engine: layout, gestures and animation. See core/src/lib.rs. */
final class Native {
    static { System.loadLibrary("panelcore"); }
    private Native() { }

    static native long create();
    static native void destroy(long h);
    static native void mode(long h, boolean full, int view, float fullHeight, boolean wide);
    static native void popup(long h, boolean attached, float inset, float width);
    static native boolean isFull(long h);
    static native void state(long h, int mask, float[] levels, float progress, int flags, int accent, float maxHeight, boolean snap);
    static native void opened(long h);
    static native int backing(long h);
    static native void detail(long h, int kind, boolean on);
    static native void rows(long h, int list, int[] ids, int[] flags);
    static native int touch(long h, int kind, float x, float y, long ms);
    static native int longPress(long h);
    static native int event(long h);
    static native float get(long h, int which);
    static native int[] frame(long h, float dt);
    static native int[] icons();
    static native String[] strings();
}
