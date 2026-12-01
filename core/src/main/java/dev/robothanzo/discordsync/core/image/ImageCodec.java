package dev.robothanzo.discordsync.core.image;

import javax.imageio.IIOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Decodes and encodes images without ever touching {@code ImageIO}'s global disk cache setting (which would affect
 * every other mod in the JVM) and without {@code Graphics2D}, so it also works on a server with no fonts or display.
 */
public final class ImageCodec {

    /** A decoded image: non-premultiplied ARGB, row by row. */
    public static final class Pixels {
        private final int width;
        private final int height;
        private final int[] argb;

        public Pixels(int width, int height, int[] argb) {
            this.width = width;
            this.height = height;
            this.argb = argb;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        /** The live pixel array (not a copy). */
        public int[] argb() {
            return argb;
        }
    }

    private ImageCodec() {
    }

    /**
     * Decodes PNG, JPEG, GIF (first frame), BMP or anything else the JDK can read.
     *
     * @param maxDecodedSide images larger than this are decoded at a reduced size (subsampled while reading, so a
     *                       huge photo never has to fit in memory); {@code 0} decodes at full size
     * @param maxSourcePixels images with more pixels than this are refused outright
     */
    public static Pixels decode(byte[] data, int maxDecodedSide, long maxSourcePixels) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("this is not an image format the server can read (PNG, JPEG, GIF and BMP are supported)");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > maxSourcePixels) {
                    throw new IOException("the image is too large (" + width + "x" + height + " pixels)");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                int step = maxDecodedSide <= 0 ? 1 : Math.max(1, Math.max(width, height) / maxDecodedSide);
                if (step > 1) {
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                BufferedImage image = reader.read(0, param);
                int w = image.getWidth();
                int h = image.getHeight();
                return new Pixels(w, h, image.getRGB(0, 0, w, h, null, 0, w));
            } catch (IIOException e) {
                throw new IOException("the image could not be decoded: " + e.getMessage(), e);
            } finally {
                reader.dispose();
            }
        }
    }

    /** Encodes ARGB pixels as a PNG. */
    public static byte[] encodePng(int[] argb, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("png");
        if (!writers.hasNext()) {
            throw new IOException("this Java runtime has no PNG encoder");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.write(image);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
