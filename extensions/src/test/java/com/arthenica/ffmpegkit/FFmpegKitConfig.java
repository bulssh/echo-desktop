package com.arthenica.ffmpegkit;

import java.util.ArrayList;
import java.util.List;

/** Test double shaped like ffmpeg-kit: loads a native library and declares JNI methods. */
public final class FFmpegKitConfig {
    public static final List<String> LOGS = new ArrayList<>();

    static {
        System.loadLibrary("ffmpegkit");
    }

    private FFmpegKitConfig() {
    }

    static native int nativeFFmpegExecute(long sessionId, String[] arguments);

    static native String getNativeVersion();

    static native double unknownNative(int a, long b, boolean c);

    static void log(long sessionId, int level, byte[] bytes) {
        LOGS.add(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
    }

    public static int run(String... args) {
        return nativeFFmpegExecute(7L, args);
    }

    public static String version() {
        return getNativeVersion();
    }

    public static double unknown() {
        return unknownNative(1, 2L, true);
    }
}
