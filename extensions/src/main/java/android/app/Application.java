package android.app;

import android.content.Context;
import android.content.ContextWrapper;
import java.io.File;

/** Desktop stand-in for android.app.Application, backed by per-extension folders. */
public class Application extends ContextWrapper {
    public Application(Context base) {
        super(base);
    }

    static Application create(final File files, final File cache, final String packageName) {
        files.mkdirs();
        cache.mkdirs();
        return new Application(new Context() {
            @Override
            public File getFilesDir() {
                return files;
            }

            @Override
            public File getCacheDir() {
                return cache;
            }

            @Override
            public String getPackageName() {
                return packageName;
            }
        });
    }
}
