package org.retromax;

public final class Native {
    static { System.loadLibrary("retromax"); }
    public static native void glInit(boolean es3);
    public static native boolean load(String core, String rom, String sysDir, String saveDir);
    public static native void frame(int w, int h);
    public static native void input(int mask, int lx, int ly, int rx, int ry);
    public static native int readAudio(short[] out, int n);
    public static native int sampleRate();
    public static native void saveSram();
    public static native void setLog(String path);
    public static native void stage(String msg);
}
