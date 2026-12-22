package android.graphics;

import java.io.File;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Desktop stand-in for android.graphics.BitmapFactory: decodes image dimensions only. */
public final class BitmapFactory {
    private BitmapFactory() {
    }

    /** Decoding options; only bounds decoding is meaningful on desktop. */
    public static class Options {
        public boolean inJustDecodeBounds;
        public int inSampleSize = 1;
        public int outWidth = -1;
        public int outHeight = -1;
        public String outMimeType;
    }

    public static Bitmap decodeFile(String pathName) {
        return decodeFile(pathName, null);
    }

    public static Bitmap decodeFile(String pathName, Options opts) {
        int[] size = readSize(new File(pathName), opts);
        if (size == null || (opts != null && opts.inJustDecodeBounds)) {
            return null;
        }
        return new Bitmap(size[0], size[1]);
    }

    private static int[] readSize(File file, Options opts) {
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            if (in == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (opts != null) {
                    opts.outWidth = w;
                    opts.outHeight = h;
                    opts.outMimeType = "image/" + reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                }
                return new int[] {w, h};
            } finally {
                reader.dispose();
            }
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }
}
