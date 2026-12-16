package android.app;

import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;

/**
 * Desktop stand-in for android.app.Activity. Activities are never started on desktop
 * (links go through the echo:// handler), the class only has to load.
 */
public class Activity extends ContextWrapper {
    private Intent intent = new Intent();

    public Activity() {
        super(ActivityThread.currentApplication());
    }

    protected void onCreate(Bundle savedInstanceState) {
    }

    public Intent getIntent() {
        return intent;
    }

    public void setIntent(Intent intent) {
        this.intent = intent;
    }

    public void runOnUiThread(Runnable action) {
        action.run();
    }

    public void finish() {
    }

    public void finishAndRemoveTask() {
    }
}
