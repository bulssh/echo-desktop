package android.net;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Desktop stand-in for android.net.Uri backed by java.net.URI (lenient like Android). */
public final class Uri {
    private final String text;
    private final URI uri;

    private Uri(String text) {
        this.text = text;
        URI parsed;
        try {
            parsed = new URI(text);
        } catch (URISyntaxException e) {
            parsed = null;
        }
        this.uri = parsed;
    }

    public static Uri parse(String text) {
        return new Uri(text == null ? "" : text);
    }

    public String getScheme() {
        return uri == null ? null : uri.getScheme();
    }

    public String getHost() {
        return uri == null ? null : uri.getHost();
    }

    public String getPath() {
        return uri == null ? null : uri.getPath();
    }

    public String getQuery() {
        return uri == null ? null : uri.getQuery();
    }

    public String getLastPathSegment() {
        List<String> s = getPathSegments();
        return s.isEmpty() ? null : s.get(s.size() - 1);
    }

    public List<String> getPathSegments() {
        String path = getPath();
        if (path == null) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (String part : path.split("/")) {
            if (!part.isEmpty()) {
                out.add(part);
            }
        }
        return out;
    }

    public String getQueryParameter(String key) {
        String q = getQuery();
        if (q == null || key == null) {
            return null;
        }
        for (String pair : q.split("&")) {
            int i = pair.indexOf('=');
            String k = i < 0 ? pair : pair.substring(0, i);
            if (k.equals(key)) {
                return i < 0 ? "" : pair.substring(i + 1);
            }
        }
        return null;
    }

    public boolean isRelative() {
        return getScheme() == null;
    }

    public boolean isAbsolute() {
        return !isRelative();
    }

    @Override
    public String toString() {
        return text;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Uri && ((Uri) o).text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
