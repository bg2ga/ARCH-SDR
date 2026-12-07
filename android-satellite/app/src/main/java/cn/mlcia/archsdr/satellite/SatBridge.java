package cn.mlcia.archsdr.satellite;

import android.app.Activity;

public final class SatBridge {
    static {
        System.loadLibrary("arch_satellite_bridge");
    }

    private SatBridge() {}

    public static native void nativeConfigure(Activity activity, String filesDir, String nativeLibDir, String outputDir);
    public static native String nativeInitialize();
    public static native String nativePipelines();
    public static native boolean nativeStart(String pipeline, long frequency, long samplerate, int gain);
    public static native void nativeStop();
    public static native String nativeStatus();
    public static native String nativeRefreshTle();
    public static native String nativeLoadTleFile(String path);
    public static native String nativeTleList();
    public static native String nativeTrack(int norad, double latitude, double longitude, double altitude);
}

