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
}
