package dev.robothanzo.discordsync.core.image;

import dev.robothanzo.discordsync.core.config.ImageFit;

import java.util.Arrays;

/** Turns any picture into the 128x128 grid of map colors a map item displays. */
public final class MapQuantizer {

    /** A map is always this many pixels wide and high. */
    public static final int SIZE = 128;

    private MapQuantizer() {
    }

    /**
     * @param dither spread the color error to neighbouring pixels (Floyd-Steinberg), which makes photos look far
     *               better with so few colors but is noisy on flat artwork
     * @return {@link #SIZE}&sup2; map color bytes, row by row; pixels the image does not cover are 0 (transparent)
     */
    public static byte[] quantize(ImageCodec.Pixels source, MapPalette palette, ImageFit fit, boolean dither) {
        int sw = source.width();
        int sh = source.height();
        // The part of the source that is shown (sx, sy, cw, ch) and where it lands on the map (dx, dy, dw, dh).
        int sx = 0;
        int sy = 0;
        int cw = sw;
        int ch = sh;
        int dx = 0;
        int dy = 0;
        int dw = SIZE;
        int dh = SIZE;
        switch (fit) {
            case FIT:
                if (sw >= sh) {
                    dh = Math.max(1, (int) Math.round(SIZE * (double) sh / sw));
                } else {
                    dw = Math.max(1, (int) Math.round(SIZE * (double) sw / sh));
                }
                dx = (SIZE - dw) / 2;
                dy = (SIZE - dh) / 2;
                break;
            case FILL:
                if (sw > sh) {
                    cw = sh;
                    sx = (sw - sh) / 2;
                } else {
                    ch = sw;
                    sy = (sh - sw) / 2;
                }
                break;
            case STRETCH:
            default:
                break;
        }

        int[] scaled = resample(source.argb(), sw, sx, sy, cw, ch, dw, dh);
        byte[] out = new byte[SIZE * SIZE];
        paint(scaled, dw, dh, dx, dy, palette, dither, out);
        return out;
    }

    /** Area-averages when shrinking and picks the nearest pixel when enlarging (which keeps pixel art crisp). */
    static int[] resample(int[] src, int stride, int sx, int sy, int cw, int ch, int dw, int dh) {
        int[] dst = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            int y0 = sy + (int) ((long) y * ch / dh);
            int y1 = Math.max(y0 + 1, sy + (int) ((long) (y + 1) * ch / dh));
            for (int x = 0; x < dw; x++) {
                int x0 = sx + (int) ((long) x * cw / dw);
                int x1 = Math.max(x0 + 1, sx + (int) ((long) (x + 1) * cw / dw));
                long a = 0;
                long r = 0;
                long g = 0;
                long b = 0;
                int count = 0;
                for (int yy = y0; yy < y1; yy++) {
                    for (int xx = x0; xx < x1; xx++) {
                        int p = src[yy * stride + xx];
                        int pa = p >>> 24;
                        a += pa;
                        r += (long) (p >> 16 & 0xFF) * pa;
                        g += (long) (p >> 8 & 0xFF) * pa;
                        b += (long) (p & 0xFF) * pa;
                        count++;
                    }
                }
                if (a == 0) {
                    dst[y * dw + x] = 0;
                } else {
                    int alpha = (int) (a / count);
                    dst[y * dw + x] = alpha << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
                }
            }
        }
        return dst;
    }

    private static void paint(int[] pixels, int w, int h, int dx, int dy, MapPalette palette, boolean dither,
                              byte[] out) {
        // Error carried to the next row (and the rest of this one), per color channel.
        int[][] current = new int[3][w + 2];
        int[][] next = new int[3][w + 2];
        for (int y = 0; y < h; y++) {
            boolean leftToRight = !dither || (y & 1) == 0; // serpentine scanning avoids diagonal streaks
            for (int i = 0; i < w; i++) {
                int x = leftToRight ? i : w - 1 - i;
                int p = pixels[y * w + x];
                if ((p >>> 24) < 128) {
                    continue; // transparent stays transparent and takes part in no error diffusion
                }
                int r = clamp((p >> 16 & 0xFF) + current[0][x + 1] / 16);
                int g = clamp((p >> 8 & 0xFF) + current[1][x + 1] / 16);
                int b = clamp((p & 0xFF) + current[2][x + 1] / 16);
                int index = palette.nearest(r, g, b);
                out[(dy + y) * SIZE + dx + x] = (byte) index;
                if (!dither) {
                    continue;
                }
                int chosen = palette.rgb(index);
                int[] error = {r - (chosen >> 16 & 0xFF), g - (chosen >> 8 & 0xFF), b - (chosen & 0xFF)};
                int ahead = leftToRight ? 1 : -1;
                for (int c = 0; c < 3; c++) {
                    current[c][x + 1 + ahead] += error[c] * 7;
                    next[c][x + 1 - ahead] += error[c] * 3;
                    next[c][x + 1] += error[c] * 5;
                    next[c][x + 1 + ahead] += error[c];
                }
            }
            int[][] swap = current;
            current = next;
            next = swap;
            for (int c = 0; c < 3; c++) {
                Arrays.fill(next[c], 0);
            }
        }
    }

    private static int clamp(int value) {
        return value < 0 ? 0 : (value > 255 ? 255 : value);
    }
}
