package android.util;

import java.nio.charset.StandardCharsets;

/** Desktop stand-in for android.util.Base64, implemented with java.util.Base64. */
public final class Base64 {
    public static final int DEFAULT = 0;
    public static final int NO_PADDING = 1;
    public static final int NO_WRAP = 2;
    public static final int CRLF = 4;
    public static final int URL_SAFE = 8;
    public static final int NO_CLOSE = 16;

    private Base64() {
    }

    public static byte[] decode(String str, int flags) {
        return decode(str.getBytes(StandardCharsets.US_ASCII), flags);
    }

    public static byte[] decode(byte[] input, int flags) {
        return decode(input, 0, input.length, flags);
    }

    public static byte[] decode(byte[] input, int offset, int len, int flags) {
        String s = new String(input, offset, len, StandardCharsets.US_ASCII).replaceAll("\\s", "");
        // Android accepts both alphabets and missing padding when decoding.
        s = s.replace('-', '+').replace('_', '/');
        try {
            return java.util.Base64.getDecoder().decode(pad(s));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("bad base-64", e);
        }
    }

    private static String pad(String s) {
        int rem = s.length() % 4;
        return rem == 0 ? s : s + "===".substring(0, 4 - rem);
    }

    public static byte[] encode(byte[] input, int flags) {
        return encode(input, 0, input.length, flags);
    }

    public static byte[] encode(byte[] input, int offset, int len, int flags) {
        return encodeToString(input, offset, len, flags).getBytes(StandardCharsets.US_ASCII);
    }

    public static String encodeToString(byte[] input, int flags) {
        return encodeToString(input, 0, input.length, flags);
    }

    public static String encodeToString(byte[] input, int offset, int len, int flags) {
        byte[] slice = java.util.Arrays.copyOfRange(input, offset, offset + len);
        java.util.Base64.Encoder encoder = (flags & URL_SAFE) != 0
                ? java.util.Base64.getUrlEncoder()
                : java.util.Base64.getEncoder();
        if ((flags & NO_PADDING) != 0) {
            encoder = encoder.withoutPadding();
        }
        String out = encoder.encodeToString(slice);
        if ((flags & NO_WRAP) == 0) {
            String eol = (flags & CRLF) != 0 ? "\r\n" : "\n";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < out.length(); i += 76) {
                sb.append(out, i, Math.min(out.length(), i + 76)).append(eol);
            }
            out = sb.toString();
        }
        return out;
    }
}
