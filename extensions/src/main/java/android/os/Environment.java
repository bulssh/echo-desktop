package android.os;

import java.io.File;

/** Desktop stand-in for android.os.Environment: "external storage" is a user-visible folder. */
public final class Environment {
    public static final String DIRECTORY_MUSIC = "Music";
    public static final String DIRECTORY_PODCASTS = "Podcasts";
    public static final String DIRECTORY_RINGTONES = "Ringtones";
    public static final String DIRECTORY_ALARMS = "Alarms";
    public static final String DIRECTORY_NOTIFICATIONS = "Notifications";
    public static final String DIRECTORY_PICTURES = "Pictures";
    public static final String DIRECTORY_MOVIES = "Movies";
    public static final String DIRECTORY_DOWNLOADS = "Download";
    public static final String DIRECTORY_DCIM = "DCIM";
    public static final String DIRECTORY_DOCUMENTS = "Documents";
    public static final String DIRECTORY_AUDIOBOOKS = "Audiobooks";
    public static final String MEDIA_MOUNTED = "mounted";

    private static volatile File externalStorage = new File(System.getProperty("java.io.tmpdir"));

    private Environment() {
    }

    public static void echoDesktopInit(File root) {
        if (root != null) {
            externalStorage = root;
        }
    }

    public static File getExternalStorageDirectory() {
        return externalStorage;
    }

    public static File getExternalStoragePublicDirectory(String type) {
        File dir = type == null ? externalStorage : new File(externalStorage, type);
        dir.mkdirs();
        return dir;
    }

    public static String getExternalStorageState() {
        return MEDIA_MOUNTED;
    }

    public static File getDataDirectory() {
        return externalStorage;
    }
}
