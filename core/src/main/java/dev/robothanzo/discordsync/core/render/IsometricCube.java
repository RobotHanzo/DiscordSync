package dev.robothanzo.discordsync.core.render;

/**
 * Draws a block as the little isometric cube the inventory shows: a top face and two side faces, each a texture
 * mapped onto a parallelogram. Every output pixel looks up which face it lies on and takes the texel from there
 * (with 2x2 supersampling so the silhouette is not jagged), which needs no 3D library.
 *
 * <p>The proportions are the game's own. {@code RenderItem} scales a unit cube by 10, turns it 45 degrees around the
 * vertical axis, tilts it 30 degrees towards the viewer and centres it in the 16 pixel slot, so it is not a square
 * hexagon: the top is a 2:1 rhombus 14.14 pixels wide, the three vertical edges are 8.66 pixels long, and the whole cube
 * is 14.14 pixels wide and 15.73 tall. Stretching it to fill the square (as an earlier version did) makes every block
 * look squat and wide next to the icons a client captured.
 *
 * <p>The view this class draws is the one {@link BoxModelRenderer} generalises to arbitrary boxes; the conventions below
 * are the ones both share (block space: {@code x} east, {@code y} up, {@code z} south):
 * <ul>
 * <li>the top face is a rhombus whose texture runs east (screen right and down) along {@code u} and south (screen left
 * and down) along {@code v}, so its far corner is the north-west one and its near corner the south-east one;</li>
 * <li>the <em>left</em> face is the one towards the <em>south</em> ({@code u} runs west to east) and the <em>right</em>
 * face the one towards the <em>east</em> ({@code u} runs south to north, which is to the right on the screen);</li>
 * <li>a face's texture runs left to right and top to bottom as seen from outside.</li>
 * </ul>
 */
public final class IsometricCube {

    /** Vanilla lights the top fully and the two visible sides at 80 % and 60 %. */
    static final double TOP_LIGHT = 1.0;
    static final double LEFT_LIGHT = 0.8;
    static final double RIGHT_LIGHT = 0.6;

    /** The cube's scale in the game, and the slot it is drawn into, both in pixels. */
    static final double SCALE = 10.0;
    static final double SLOT = 16.0;
    /** Half the width of the top rhombus: the diagonal of a unit face, seen from above, halved. */
    static final double HALF_WIDTH = SCALE * Math.sqrt(0.5) / SLOT;
    /** Half the height of the top rhombus: the tilt of 30 degrees halves what the 45 degree turn makes of it. */
    static final double HALF_DEPTH = HALF_WIDTH / 2;
    /** A vertical edge, foreshortened by the tilt (cos 30 degrees). */
    static final double EDGE = SCALE * Math.sqrt(0.75) / SLOT;
    /** Where the top corner of a full block lies, so that the cube is centred in the slot. */
    static final double TOP = 0.5 - (2 * HALF_DEPTH + EDGE) / 2;

    private IsometricCube() {
    }

    /**
     * @param height 1 for a full block, less for slabs and the like; the block sits on the bottom of the square
     */
    public static void draw(Canvas canvas, int size, Texture top, Texture left, Texture right, double height) {
        double h = Math.max(0.05, Math.min(1.0, height));
        double topY = TOP + EDGE * (1.0 - h); // y of the top corner
        double edge = EDGE * h;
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
                        int color = colorAt(nx, ny, topY, h, edge, top, left, right);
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
    private static int colorAt(double nx, double ny, double topY, double h, double edge, Texture top, Texture left,
                               Texture right) {
        // Top face: a rhombus from the top corner, spanned by (HALF_WIDTH, HALF_DEPTH) and (-HALF_WIDTH, HALF_DEPTH).
        double dx = (nx - 0.5) / HALF_WIDTH;
        double dy = (ny - topY) / HALF_DEPTH;
        double u = (dy + dx) / 2;
        double v = (dy - dx) / 2;
        if (inside(u) && inside(v)) {
            return Canvas.shade(top.sample(u, v), TOP_LIGHT);
        }
        // Left face: from the left corner, spanned by (HALF_WIDTH, HALF_DEPTH) across and (0, edge) down.
        dx = nx - (0.5 - HALF_WIDTH);
        dy = ny - (topY + HALF_DEPTH);
        u = dx / HALF_WIDTH;
        v = (dy - u * HALF_DEPTH) / edge;
        if (inside(u) && inside(v)) {
            return Canvas.shade(left.sample(u, (1.0 - h) + v * h), LEFT_LIGHT);
        }
        // Right face: from the front corner, spanned by (HALF_WIDTH, -HALF_DEPTH) across and (0, edge) down.
        dx = nx - 0.5;
        dy = ny - (topY + 2 * HALF_DEPTH);
        u = dx / HALF_WIDTH;
        v = (dy + u * HALF_DEPTH) / edge;
        if (inside(u) && inside(v)) {
            return Canvas.shade(right.sample(u, (1.0 - h) + v * h), RIGHT_LIGHT);
        }
        return 0;
    }

    private static boolean inside(double t) {
        return t >= 0.0 && t < 1.0;
    }
}
