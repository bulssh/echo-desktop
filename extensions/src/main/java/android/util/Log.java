package android.util;

import java.io.PrintWriter;
import java.io.StringWriter;

/** Desktop stand-in for android.util.Log, routed to the JDK platform logger. */
public final class Log {
    public static final int VERBOSE = 2;
    public static final int DEBUG = 3;
    public static final int INFO = 4;
    public static final int WARN = 5;
    public static final int ERROR = 6;
    public static final int ASSERT = 7;

    private static final System.Logger LOGGER = System.getLogger("extension");

    private Log() {
    }

    private static int log(System.Logger.Level level, String tag, String msg, Throwable tr) {
        String text = "[" + tag + "] " + msg;
        if (tr != null) {
            LOGGER.log(level, text, tr);
        } else {
            LOGGER.log(level, text);
        }
        return text.length();
    }

    public static int v(String tag, String msg) {
        return log(System.Logger.Level.TRACE, tag, msg, null);
    }

    public static int v(String tag, String msg, Throwable tr) {
        return log(System.Logger.Level.TRACE, tag, msg, tr);
    }

    public static int d(String tag, String msg) {
        return log(System.Logger.Level.DEBUG, tag, msg, null);
    }

    public static int d(String tag, String msg, Throwable tr) {
        return log(System.Logger.Level.DEBUG, tag, msg, tr);
    }

    public static int i(String tag, String msg) {
        return log(System.Logger.Level.INFO, tag, msg, null);
    }

    public static int i(String tag, String msg, Throwable tr) {
        return log(System.Logger.Level.INFO, tag, msg, tr);
    }

    public static int w(String tag, String msg) {
        return log(System.Logger.Level.WARNING, tag, msg, null);
    }

    public static int w(String tag, String msg, Throwable tr) {
        return log(System.Logger.Level.WARNING, tag, msg, tr);
    }

    public static int w(String tag, Throwable tr) {
        return log(System.Logger.Level.WARNING, tag, "", tr);
    }

    public static int e(String tag, String msg) {
        return log(System.Logger.Level.ERROR, tag, msg, null);
    }

    public static int e(String tag, String msg, Throwable tr) {
        return log(System.Logger.Level.ERROR, tag, msg, tr);
    }

    public static int wtf(String tag, String msg) {
        return log(System.Logger.Level.ERROR, tag, msg, null);
    }

    public static boolean isLoggable(String tag, int level) {
        return level >= INFO;
    }

    public static String getStackTraceString(Throwable tr) {
        if (tr == null) {
            return "";
        }
        StringWriter sw = new StringWriter();
        tr.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
