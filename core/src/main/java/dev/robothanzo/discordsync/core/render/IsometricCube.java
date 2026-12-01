package dev.robothanzo.discordsync.core.render;

/**
 * Draws a block as the little isometric cube the inventory shows: a top face and two side faces, each a texture
 * mapped onto a parallelogram. Every output pixel looks up which face it lies on and takes the texel from there
 * (with 2x2 supersampling so the silhouette is not jagged), which needs no 3D library.
 *
 * <p>The cube fills a square. Its outline is a hexagon: the top corner at the top middle, the left and right corners a
 * quarter of the way down, the front corner in the exact middle and the bottom corner at the bottom middle.
 */
public final class IsometricCube {

    /** Vanilla lights the top fully and the two visible sides at 80 % and 60 %. */
    private static final double TOP_LIGHT = 1.0;
    private static final double LEFT_LIGHT = 0.8;
    private static final double RIGHT_LIGHT = 0.6;

    private IsometricCube() {
    }

    /**
     * @param height 1 for a full block, less for slabs and the like; the block sits on the bottom of the square
     */
    public static void draw(Canvas canvas, int size, Texture top, Texture left, Texture right, double height) {
        double h = Math.max(0.05, Math.min(1.0, height));
        double topY = 0.5 * (1.0 - h); // y of the top corner
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                long a = 0;
                long r = 0;
                long g = 0;
                long b = 0;
                for (int sy = 0; sy < 2; sy++) {
                    for (int sx = 0; sx < 2; sx++) {
                        double nx = (px + 0.25 + 0.5 * sx) / size;
                        double ny = (py + 0.25 + 0.5 * sy) / size;
                        int color = colorAt(nx, ny, topY, h, top, left, right);
                        int alpha = color >>> 24;
                        a += alpha;
                        r += (long) (color >> 16 & 0xFF) * alpha;
                        g += (long) (color >> 8 & 0xFF) * alpha;
                        b += (long) (color & 0xFF) * alpha;
                    }
                }
                if (a > 0) {
                    int rgb = (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
                    canvas.blend(px, py, (int) (a / 4) << 24 | rgb);
                }
            }
        }
    }

    /** The color of the cube at a normalised position, or 0 (clear) outside it. */
    private static int colorAt(double nx, double ny, double topY, double h, Texture top, Texture left, Texture right) {
        // Top face: a rhombus from the top corner, spanned by (0.5, 0.25) and (-0.5, 0.25).
        double dx = nx - 0.5;
        double dy = ny - topY;
        double u = dx + 2 * dy;
        double v = 2 * dy - dx;
        if (inside(u) && inside(v)) {
            return Canvas.shade(top.sample(u, v), TOP_LIGHT);
        }
        // Left face: from the left corner, spanned by (0.5, 0.25) across and (0, 0.5 * h) down.
        dx = nx;
        dy = ny - (topY + 0.25);
        u = 2 * dx;
        v = (2 * dy - dx) / h;
        if (inside(u) && inside(v)) {
            return Canvas.shade(left.sample(u, (1.0 - h) + v * h), LEFT_LIGHT);
        }
        // Right face: from the front corner, spanned by (0.5, -0.25) across and (0, 0.5 * h) down.
        dx = nx - 0.5;
        dy = ny - (topY + 0.5);
        u = 2 * dx;
        v = (2 * dy + dx) / h;
        if (inside(u) && inside(v)) {
            return Canvas.shade(right.sample(u, (1.0 - h) + v * h), RIGHT_LIGHT);
        }
        return 0;
    }

    private static boolean inside(double t) {
        return t >= 0.0 && t < 1.0;
    }
}
