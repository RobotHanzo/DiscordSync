package dev.robothanzo.discordsync.core.render;

/** A decoded texture: non-premultiplied ARGB pixels. */
public final class Texture {

    private final int width;
    private final int height;
    private final int[] argb;

    public Texture(int width, int height, int[] argb) {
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

    /** The pixel at integer coordinates, clamped to the edges. */
    public int pixel(int x, int y) {
        int cx = x < 0 ? 0 : (x >= width ? width - 1 : x);
        int cy = y < 0 ? 0 : (y >= height ? height - 1 : y);
        return argb[cy * width + cx];
    }

    /** The pixel under the normalised position {@code (u, v)} (each 0 to 1), nearest-neighbour. */
    public int sample(double u, double v) {
        return pixel((int) Math.floor(u * width), (int) Math.floor(v * height));
    }

    /**
     * {@link #sample} of a surface that shows more than one texel a pixel, as the game draws it: between the two
     * nearest of its mipmaps, each texel of which is the gamma weighted average of a square of texels.
     *
     * @param level the base 2 logarithm of the texels a pixel; 0 or less is {@link #sample}
     */
    int sample(double u, double v, double level) {
        int deepest = Math.min(4, 31 - Integer.numberOfLeadingZeros(Math.min(width, height)));
        double clamped = Math.max(0.0, Math.min(deepest, level));
        int finer = (int) clamped;
        int fine = mipmap(u, v, finer);
        double share = clamped - finer;
        if (share == 0) {
            return fine;
        }
        int coarse = mipmap(u, v, finer + 1);
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            double from = fine >>> shift & 0xFF;
            out |= (int) Math.round(from + share * ((coarse >>> shift & 0xFF) - from)) << shift;
        }
        return out;
    }

    private int mipmap(double u, double v, int level) {
        if (level == 0) {
            return sample(u, v);
        }
        int side = 1 << level;
        int x0 = (int) Math.floor(u * width) >> level << level;
        int y0 = (int) Math.floor(v * height) >> level << level;
        double[] sum = new double[3];
        int alpha = 0;
        int seen = 0;
        for (int y = y0; y < y0 + side; y++) {
            for (int x = x0; x < x0 + side; x++) {
                int texel = pixel(x, y);
                alpha += texel >>> 24;
                if (texel >>> 24 != 0) { // a clear texel has no colour to share
                    seen++;
                    for (int i = 0; i < 3; i++) {
                        sum[i] += Math.pow((texel >>> 8 * i & 0xFF) / 255.0, 2.2);
                    }
                }
            }
        }
        int out = alpha / (side * side) << 24;
        for (int i = 0; i < 3 && seen > 0; i++) {
            out |= (int) Math.round(255 * Math.pow(sum[i] / seen, 1 / 2.2)) << 8 * i;
        }
        return out;
    }
}
