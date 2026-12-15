package android.app;

import android.os.Environment;
import java.io.File;

/**
 * Desktop stand-in for the hidden android.app.ActivityThread. Extensions reach the
 * application through {@code ActivityThread.currentApplication()} via reflection.
 * One copy of this class is defined per extension class loader, so each extension
 * gets its own folders.
 */
public final class ActivityThread {
    private static volatile Application application;

    private ActivityThread() {
    }

    public static Application currentApplication() {
        Application app = application;
        if (app == null) {
            throw new IllegalStateException("Echo Desktop: application not initialised for this extension");
        }
        return app;
    }

    /** Called once by the host right after the extension class loader is created. */
    public static void echoDesktopInit(File files, File cache, File externalStorage, String packageName) {
        application = Application.create(files, cache, packageName);
        Environment.echoDesktopInit(externalStorage);
    }
}
