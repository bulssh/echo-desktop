package android.content;

import java.io.File;

/** Desktop stand-in for the Android Context: only file locations are supported. */
public abstract class Context {
    public abstract File getFilesDir();

    public abstract File getCacheDir();

    public abstract String getPackageName();

    public File getExternalFilesDir(String type) {
        File dir = type == null ? new File(getFilesDir(), "external") : new File(new File(getFilesDir(), "external"), type);
        dir.mkdirs();
        return dir;
    }

    public File getExternalCacheDir() {
        return getCacheDir();
    }

    public File getDataDir() {
        return getFilesDir().getParentFile();
    }

    public Context getApplicationContext() {
        return this;
    }

    /** Activities do not exist on desktop: links are opened by the application itself. */
    public void startActivity(Intent intent) {
        android.util.Log.w("EchoDesktop", "startActivity ignored: " + intent);
    }
}
