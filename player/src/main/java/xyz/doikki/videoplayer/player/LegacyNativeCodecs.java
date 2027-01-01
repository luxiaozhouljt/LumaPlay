package xyz.doikki.videoplayer.player;

import android.os.Build;
import android.system.Os;
import android.system.OsConstants;

/** The bundled IJK and optional FFmpeg builds predate large-page Android. */
public final class LegacyNativeCodecs {
    private LegacyNativeCodecs() {}

    // JNI_OnLoad can terminate the process before Java can handle a linkage error.
    public static boolean supported() {
        return Build.VERSION.SDK_INT < 21 || Os.sysconf(OsConstants._SC_PAGESIZE) == 4096;
    }
}
