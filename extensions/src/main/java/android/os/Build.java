package android.os;

/** Desktop stand-in for android.os.Build. Values describe a generic modern device. */
public final class Build {
    public static final String MANUFACTURER = "EchoDesktop";
    public static final String MODEL = "Windows";
    public static final String BRAND = "EchoDesktop";
    public static final String DEVICE = "desktop";
    public static final String PRODUCT = "desktop";
    public static final String[] SUPPORTED_ABIS = {"x86_64"};
    public static final String[] SUPPORTED_64_BIT_ABIS = {"x86_64"};
    public static final String[] SUPPORTED_32_BIT_ABIS = {};

    private Build() {
    }

    /** Version information. */
    public static final class VERSION {
        public static final int SDK_INT = 34;
        public static final String RELEASE = "14";

        private VERSION() {
        }
    }

    /** Known SDK levels. */
    public static final class VERSION_CODES {
        public static final int N = 24;
        public static final int O = 26;
        public static final int P = 28;
        public static final int Q = 29;
        public static final int R = 30;
        public static final int S = 31;
        public static final int TIRAMISU = 33;
        public static final int UPSIDE_DOWN_CAKE = 34;

        private VERSION_CODES() {
        }
    }
}
