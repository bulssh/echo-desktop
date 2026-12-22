package android.content;

import android.net.Uri;

/** Minimal desktop stand-in for android.content.Intent (carries an action and a URI). */
public class Intent {
    public static final String ACTION_VIEW = "android.intent.action.VIEW";
    private final String action;
    private final Uri data;

    public Intent() {
        this(null, null);
    }

    public Intent(String action) {
        this(action, null);
    }

    public Intent(String action, Uri data) {
        this.action = action;
        this.data = data;
    }

    public String getAction() {
        return action;
    }

    public Uri getData() {
        return data;
    }

    @Override
    public String toString() {
        return "Intent{" + action + ", " + data + "}";
    }
}
