package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.image.ImageCodec;

import java.io.IOException;

/**
 * A drawing surface made of plain ARGB integers. Everything is drawn by hand instead of with {@code Graphics2D}
 * because Java2D text and compositing depend on fonts and native libraries that a headless server may lack, while
 * this behaves the same on every machine.
 */
public final class Canvas {

    private final int width;
    private final int height;
    private final int[] pixels;

    public Canvas(int width, int height) {
        this.width = width;
        this.height = height;
        this.pixels = new int[width * height];
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int pixel(int x, int y) {
        return pixels[y * width + x];
    }

    /** Draws one pixel over what is there; positions outside the canvas are ignored. */
    public void blend(int x, int y, int argb) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return;
        }
        int i = y * width + x;
        pixels[i] = over(pixels[i], argb);
    }

    public void fillRect(int x, int y, int w, int h, int argb) {
        for (int yy = Math.max(0, y); yy < Math.min(height, y + h); yy++) {
            for (int xx = Math.max(0, x); xx < Math.min(width, x + w); xx++) {
                pixels[yy * width + xx] = over(pixels[yy * width + xx], argb);
            }
        }
    }

    /** A rectangle that fades from one color at its top edge to another at its bottom edge. */
    public void fillVerticalGradient(int x, int y, int w, int h, int topArgb, int bottomArgb) {
        for (int row = 0; row < h; row++) {
            double t = h <= 1 ? 0.0 : row / (double) (h - 1);
            fillRect(x, y + row, w, 1, mix(topArgb, bottomArgb, t));
        }
    }

    /** Draws another canvas on top of this one with its top-left corner at {@code (x, y)}. */
    public void draw(Canvas other, int x, int y) {
        for (int yy = 0; yy < other.height; yy++) {
            for (int xx = 0; xx < other.width; xx++) {
                blend(x + xx, y + yy, other.pixels[yy * other.width + xx]);
            }
        }
    }

    /** A copy enlarged by a whole factor, each pixel becoming a block (crisp, like the game's GUI scale). */
    public Canvas scaled(int factor) {
        if (factor == 1) {
            return copy();
        }
        Canvas out = new Canvas(width * factor, height * factor);
        for (int y = 0; y < out.height; y++) {
            for (int x = 0; x < out.width; x++) {
                out.pixels[y * out.width + x] = pixels[(y / factor) * width + x / factor];
            }
        }
        return out;
    }

    public Canvas copy() {
        Canvas out = new Canvas(width, height);
        System.arraycopy(pixels, 0, out.pixels, 0, pixels.length);
        return out;
    }

    public byte[] toPng() throws IOException {
        return ImageCodec.encodePng(pixels, width, height);
    }

    /** Replaces one pixel without blending; positions outside the canvas are ignored. */
    public void set(int x, int y, int argb) {
        if (x >= 0 && y >= 0 && x < width && y < height) {
            pixels[y * width + x] = argb;
        }
    }

    // ------------------------------------------------------------------ color math

    /** Standard "source over destination" alpha blending of two non-premultiplied ARGB colors. */
    public static int over(int dst, int src) {
        int sa = src >>> 24;
        if (sa == 255) {
            return src;
        }
        if (sa == 0) {
            return dst;
        }
        int da = dst >>> 24;
        if (da == 0) {
            return src;
        }
        // Result alpha in 0..255*255 fixed point to keep the division exact enough.
        int outA255 = sa * 255 + da * (255 - sa);
        int r = blendChannel(src >> 16 & 0xFF, sa * 255, dst >> 16 & 0xFF, da * (255 - sa), outA255);
        int g = blendChannel(src >> 8 & 0xFF, sa * 255, dst >> 8 & 0xFF, da * (255 - sa), outA255);
        int b = blendChannel(src & 0xFF, sa * 255, dst & 0xFF, da * (255 - sa), outA255);
        int a = (outA255 + 127) / 255;
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int blendChannel(int s, int sWeight, int d, int dWeight, int total) {
        return (s * sWeight + d * dWeight + total / 2) / total;
    }

    /** Linear mix of two ARGB colors, {@code t} from 0 (all {@code a}) to 1 (all {@code b}). */
    public static int mix(int a, int b, double t) {
        int out = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            int ca = a >>> shift & 0xFF;
            int cb = b >>> shift & 0xFF;
            out |= (int) Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }

    /** Multiplies the RGB of an ARGB color by {@code factor} (alpha untouched). */
    public static int shade(int argb, double factor) {
        int r = (int) Math.min(255, Math.round((argb >> 16 & 0xFF) * factor));
        int g = (int) Math.min(255, Math.round((argb >> 8 & 0xFF) * factor));
        int b = (int) Math.min(255, Math.round((argb & 0xFF) * factor));
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    /** Multiplies each channel of an ARGB color by the matching channel of {@code 0xRRGGBB} (a tint). */
    public static int tint(int argb, int rgb) {
        int r = (argb >> 16 & 0xFF) * (rgb >> 16 & 0xFF) / 255;
        int g = (argb >> 8 & 0xFF) * (rgb >> 8 & 0xFF) / 255;
        int b = (argb & 0xFF) * (rgb & 0xFF) / 255;
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }
}
