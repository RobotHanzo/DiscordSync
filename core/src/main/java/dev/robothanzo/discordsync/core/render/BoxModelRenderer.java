package dev.robothanzo.discordsync.core.render;

import java.util.Collections;
import java.util.List;

/**
 * Draws a handful of textured boxes through the same isometric inventory view as {@link IsometricCube}, which is the
 * special case of one unit box with three faces. Every output sample casts an orthographic ray into the scene and takes
 * the texel of the nearest surface it meets; texels that are (nearly) transparent are skipped so the ray carries on to
 * whatever is behind them, which is what makes hollow frames, panels with holes and glass work. Like
 * {@link IsometricCube} it takes one sample at the centre of each pixel, as the game does.
 *
 * <h2>Conventions</h2>
 *
 * <p><b>Block space</b> is Minecraft's: {@code x} grows east, {@code y} up and {@code z} south (north is {@code -Z},
 * west {@code -X}); a block is {@code 0..1} on every axis.
 *
 * <p><b>Model transform.</b> A point {@code q} of block space is first put in place, {@code p = scale * (q + t)}, which
 * is {@code glScalef(scale)} followed by {@code glTranslatef(t)} in a Minecraft item renderer. The default of vanilla
 * block items is {@code scale 1, t = (-0.5, -0.5, -0.5)}, which centres the unit block in the slot; BuildCraft's facade
 * item uses {@code scale 1.1, t = (-0.3, -0.35, -0.7)}.
 *
 * <p><b>View.</b> {@code RenderItem} (and {@code ForgeHooksClient.renderInventoryItem}) scale by 10, tilt by 210 degrees
 * around {@code X}, turn by 45 around {@code Y} and then by -90 around {@code Y}, in a 16 pixel slot. Seen in the unit of
 * the slot (a square of side 1 with its origin at the top left, {@code y} down) a point {@code p} lands at
 *
 * <pre>
 *   sx = 0.5 + HW * (px - pz)         HW   = 10 * sqrt(1/2) / 16 = 0.4419   (half the width of the top rhombus)
 *   sy = 0.5 + HD * (px + pz) - E * py  HD   = HW / 2              = 0.2210   (half its height)
 *                                      E    = 10 * sqrt(3/4) / 16 = 0.5413   (a vertical edge, foreshortened by 30 degrees)
 * </pre>
 *
 * which is exactly the geometry {@link IsometricCube} draws: east is right and down, south is left and down, up is up.
 * The viewer looks along {@code (-K, -1/2, -K)} with {@code K = sqrt(3/8)}, so the faces that face it are <em>up</em>,
 * <em>south</em> (the left one) and <em>east</em> (the right one); down, north and west are back faces, which are
 * only seen from the inside through a transparent texel of a nearer surface, and only if the box has a texture for
 * them. Nothing is culled: a face is drawn from either side.
 *
 * <p><b>Texture mapping</b> is that of {@code RenderBlocks.renderFace*}: on every face the texture is cropped to the
 * extent of the box on that face and runs left to right and top to bottom as seen from outside the box (so {@code u} runs
 * {@code +X} on south, up and down faces, {@code -X} on north, {@code +Z} on west, {@code -Z} on east; {@code v} runs
 * {@code +Z} on up and down faces and downwards, as {@code 1 - y}, on the vertical ones). The default crop of a face is
 * {@code u} over the extent of the horizontal axis (X or Z) and {@code v} over the extent of Z, or over
 * {@code [1 - y1, 1 - y0]} for the vertical faces; {@link Part#texture(int, Texture, double, double, double, double)}
 * replaces it.
 *
 * <p><b>Shading</b> is that of the game's inventory, as {@link IsometricCube}: up 1.0 (see
 * {@link IsometricCube#TOP_TINT_LIGHT}), south 0.637 and east 0.435. The faces this view never shows get what the same
 * two lights make of them: down 0.4, north 0.746 and west 0.722.
 *
 * <p><b>Output</b> is clipped to the {@code size x size} square at the canvas origin, even when a scaled model
 * would overflow the slot.
 */
public final class BoxModelRenderer {

    /** Face numbers, the same as Minecraft 1.7.10's sides. */
    public static final int DOWN = 0;
    public static final int UP = 1;
    public static final int NORTH = 2;
    public static final int SOUTH = 3;
    public static final int WEST = 4;
    public static final int EAST = 5;
    /** The light of a {@link Quad} that glows: drawn as bright as its texture. */
    public static final int UNLIT = 6;

    /** Texels with less alpha than this (out of 255) are skipped, so the ray goes on to the surface behind them. */
    static final int MIN_ALPHA = 8;

    private static final double[] LIGHT = {0.4, IsometricCube.TOP_LIGHT, 0.7459, IsometricCube.LEFT_LIGHT, 0.7216,
        IsometricCube.RIGHT_LIGHT, 1.0};

    /** Components of the unit vector along which the viewer looks (towards the viewer: +K, +1/2, +K). */
    private static final double TOWARDS_VIEWER_HORIZONTAL = Math.sqrt(0.375);
    private static final double TOWARDS_VIEWER_UP = 0.5;
    private static final double EXTENT_EPSILON = 1e-9;
    private static final double BELOW_ONE = 1.0 - 1e-9;

    private BoxModelRenderer() {
    }

    /** One textured box; any face without a texture is not drawn. Not thread-safe: build one per render. */
    public static final class Part {
        private final double x0;
        private final double y0;
        private final double z0;
        private final double x1;
        private final double y1;
        private final double z1;
        private final Texture[] textures = new Texture[6];
        private final double[][] crops = new double[6][];

        /** A box between two opposite corners in block space, given in any order. */
        public Part(double x0, double y0, double z0, double x1, double y1, double z1) {
            this.x0 = Math.min(x0, x1);
            this.y0 = Math.min(y0, y1);
            this.z0 = Math.min(z0, z1);
            this.x1 = Math.max(x0, x1);
            this.y1 = Math.max(y0, y1);
            this.z1 = Math.max(z0, z1);
        }

        /** Textures a face (one of {@link #DOWN}..{@link #EAST}) with the default crop. */
        public Part texture(int face, Texture texture) {
            textures[face] = texture;
            crops[face] = null;
            return this;
        }

        /**
         * Textures a face with a replacement crop: {@code (u0, v0)} of the texture is drawn at the face's top left corner
         * as seen from outside (the north-west corner of up and down faces) and {@code (u1, v1)} at the opposite one.
         */
        public Part texture(int face, Texture texture, double u0, double v0, double u1, double v1) {
            textures[face] = texture;
            crops[face] = new double[] {u0, v0, u1, v1};
            return this;
        }

        /** Whether any face has a texture. */
        public boolean hasTexture() {
            for (Texture texture : textures) {
                if (texture != null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * A flat four-cornered surface, drawn from either side as the triangles {@code (0, 1, 3)} and {@code (1, 2, 3)}
     * (the diagonal pictures drawn by the game show) and lit as one of the six faces of a box. Where it is squeezed to
     * more than one texel a pixel its texture is mipmapped, as the game's is.
     */
    public static final class Quad {
        private static final int[][] TRIANGLES = {{0, 1, 3}, {1, 2, 3}};

        private final double[][] corners;
        private final Texture texture;
        private final int light;

        /**
         * @param light   the face ({@link #DOWN}..{@link #EAST}) whose lighting it gets, or {@link #UNLIT}
         * @param corners four of {@code {x, y, z, u, v}}: a point of block space and the texture position drawn there
         */
        public Quad(Texture texture, int light, double[]... corners) {
            this.texture = texture;
            this.light = light;
            this.corners = corners;
        }

        /**
         * Where the ray {@code origin + t * direction} meets the surface.
         *
         * @param uv receives the texture position there and which of the two triangles it is in
         * @return {@code t}, or {@code NaN} when it misses
         */
        private double hit(double[] origin, double[] direction, double[] uv) {
            for (int triangle = 0; triangle < 2; triangle++) {
                double[] a = corners[TRIANGLES[triangle][0]];
                double[] b = corners[TRIANGLES[triangle][1]];
                double[] c = corners[TRIANGLES[triangle][2]];
                double[] ab = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
                double[] ac = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
                double[] p = cross(direction, ac);
                double det = dot(ab, p);
                if (Math.abs(det) < EXTENT_EPSILON) {
                    continue; // edge on, or two corners in one place
                }
                double[] from = {origin[0] - a[0], origin[1] - a[1], origin[2] - a[2]};
                double[] q = cross(from, ab);
                double s = dot(from, p) / det;
                double r = dot(direction, q) / det;
                if (s >= -EXTENT_EPSILON && r >= -EXTENT_EPSILON && s + r <= 1 + EXTENT_EPSILON) {
                    uv[0] = a[3] + s * (b[3] - a[3]) + r * (c[3] - a[3]);
                    uv[1] = a[4] + s * (b[4] - a[4]) + r * (c[4] - a[4]);
                    uv[2] = triangle;
                    return dot(ac, q) / det;
                }
            }
            return Double.NaN;
        }

        /**
         * The mipmap level of a triangle: the base 2 logarithm of the texels a pixel along the screen axis that has
         * more of them, as OpenGL has it.
         */
        private double level(int triangle, int size, double scale, double tx, double ty, double tz) {
            double[][] at = new double[3][];
            double[][] on = new double[3][];
            for (int i = 0; i < 3; i++) {
                on[i] = corners[TRIANGLES[triangle][i]];
                at[i] = project(on[i][0], on[i][1], on[i][2], scale, tx, ty, tz);
            }
            double x1 = (at[1][0] - at[0][0]) * size;
            double y1 = (at[1][1] - at[0][1]) * size;
            double x2 = (at[2][0] - at[0][0]) * size;
            double y2 = (at[2][1] - at[0][1]) * size;
            double det = x1 * y2 - x2 * y1;
            if (Math.abs(det) < EXTENT_EPSILON) {
                return 0;
            }
            double u1 = (on[1][3] - on[0][3]) * texture.width();
            double u2 = (on[2][3] - on[0][3]) * texture.width();
            double v1 = (on[1][4] - on[0][4]) * texture.height();
            double v2 = (on[2][4] - on[0][4]) * texture.height();
            double across = Math.hypot((u1 * y2 - u2 * y1) / det, (v1 * y2 - v2 * y1) / det);
            double down = Math.hypot((u2 * x1 - u1 * x2) / det, (v2 * x1 - v1 * x2) / det);
            return Math.max(0, Math.log(Math.max(across, down)) / Math.log(2));
        }

        /** The lit color at a texture position, {@code 0} where the texture is clear. */
        private int color(double[] uv, double level) {
            int color = texture.sample(Math.max(0.0, Math.min(BELOW_ONE, uv[0])),
                Math.max(0.0, Math.min(BELOW_ONE, uv[1])), level);
            return (color >>> 24) < MIN_ALPHA ? 0 : Canvas.shade(color, LIGHT[light]);
        }

        private static double[] cross(double[] a, double[] b) {
            return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        }

        private static double dot(double[] a, double[] b) {
            return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        }
    }

    /**
     * Where a point of block space lands in the slot under a model transform, in the unit of the slot (x right, y down,
     * both {@code 0..1} for something that fits).
     *
     * @return {@code {sx, sy}}
     */
    public static double[] project(double x, double y, double z, double scale, double tx, double ty, double tz) {
        double px = scale * (x + tx);
        double py = scale * (y + ty);
        double pz = scale * (z + tz);
        return new double[] {0.5 + IsometricCube.HALF_WIDTH * (px - pz),
            0.5 + IsometricCube.HALF_DEPTH * (px + pz) - IsometricCube.EDGE * py};
    }

    /**
     * Draws the boxes into the top left {@code size x size} pixels of the canvas with the default model transform (the
     * unit block centred, like a vanilla block item).
     */
    public static void draw(Canvas canvas, int size, List<Part> parts) {
        draw(canvas, size, parts, 1.0, -0.5, -0.5, -0.5);
    }

    /**
     * Draws the boxes into the top left {@code size x size} pixels of the canvas.
     *
     * @param scale must be positive
     * @param tx    the model transform {@code p = scale * (q + (tx, ty, tz))}, see the class comment
     */
    public static void draw(Canvas canvas, int size, List<Part> parts, double scale, double tx, double ty, double tz) {
        draw(canvas, size, parts, Collections.<Quad>emptyList(), scale, tx, ty, tz);
    }

    /** As above, with quads among the boxes. */
    public static void draw(Canvas canvas, int size, List<Part> parts, List<Quad> quads, double scale, double tx,
                            double ty, double tz) {
        if (!(scale > 0) || Double.isInfinite(scale)) {
            throw new IllegalArgumentException("The model scale must be positive: " + scale);
        }
        if (Double.isNaN(tx + ty + tz) || Double.isInfinite(tx + ty + tz)) {
            throw new IllegalArgumentException("The model translation must be finite");
        }
        Scene scene = new Scene(parts, quads, size, scale, tx, ty, tz);
        if (scene.count == 0 && scene.quads.length == 0) {
            return;
        }
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                int color = scene.colorAt((px + 0.5) / size, (py + 0.5) / size);
                if (color >>> 24 != 0) {
                    canvas.blend(px, py, color);
                }
            }
        }
    }

    /** The boxes in the form the ray casting wants them, plus the scratch space of one render. */
    private static final class Scene {
        private final Part[] parts;
        private final double scale;
        private final double tx;
        private final double ty;
        private final double tz;
        private int count;
        private final Quad[] quads;
        private final double[] hitDepth;
        private final int[] hitKey;
        private final double[][] quadLevel; // by quad and triangle: its mipmap level
        private final int[] quadColor; // by quad, at the current position
        private final int[] colors;
        private final double[] uv = new double[3];

        Scene(List<Part> all, List<Quad> added, int size, double scale, double tx, double ty, double tz) {
            this.scale = scale;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            Part[] kept = new Part[all.size()];
            for (Part part : all) {
                if (part.hasTexture() && part.x1 - part.x0 > EXTENT_EPSILON && part.y1 - part.y0 > EXTENT_EPSILON
                    && part.z1 - part.z0 > EXTENT_EPSILON) {
                    kept[count++] = part;
                }
            }
            this.parts = kept;
            this.quads = added.toArray(new Quad[0]);
            this.hitDepth = new double[2 * count + quads.length];
            this.hitKey = new int[2 * count + quads.length];
            this.quadColor = new int[quads.length];
            this.quadLevel = new double[quads.length][2];
            for (int i = 0; i < quads.length; i++) {
                for (int triangle = 0; triangle < 2; triangle++) {
                    quadLevel[i][triangle] = quads[i].level(triangle, size, scale, tx, ty, tz);
                }
            }
            this.colors = new int[2 * count + quads.length];
        }

        /** The color seen at a position of the slot, {@code 0} (clear) where nothing is. */
        int colorAt(double nx, double ny) {
            // The ray: the points of model space that land at (nx, ny). Its point on the plane py = 0 comes from
            // inverting the projection, and it runs along (K, 1/2, K) with K = sqrt(3/8) towards the viewer.
            double across = (nx - 0.5) / IsometricCube.HALF_WIDTH; // px - pz
            double down = (ny - 0.5) / IsometricCube.HALF_DEPTH; // px + pz, where py = 0
            double q0x = (across + down) / 2 / scale - tx;
            double q0y = -ty;
            double q0z = (down - across) / 2 / scale - tz;
            // Block space is the model space divided by the scale, so depth t stays comparable between boxes.
            double dx = TOWARDS_VIEWER_HORIZONTAL / scale;
            double dy = TOWARDS_VIEWER_UP / scale;
            double dz = dx;

            int hits = 0;
            for (int i = 0; i < count; i++) {
                Part part = parts[i];
                double xLo = (part.x0 - q0x) / dx;
                double xHi = (part.x1 - q0x) / dx;
                double yLo = (part.y0 - q0y) / dy;
                double yHi = (part.y1 - q0y) / dy;
                double zLo = (part.z0 - q0z) / dx;
                double zHi = (part.z1 - q0z) / dx;
                // Going towards the viewer the ray enters a box through its down, north or west face and leaves it
                // through its up, south or east face; that last one is the surface the viewer sees.
                double enter = Math.max(xLo, Math.max(yLo, zLo));
                double leave = Math.min(xHi, Math.min(yHi, zHi));
                if (!(leave > enter)) {
                    continue;
                }
                int front = yHi <= zHi && yHi <= xHi ? UP : (zHi <= xHi ? SOUTH : EAST);
                if (part.textures[front] != null) {
                    hitDepth[hits] = leave;
                    hitKey[hits++] = i * 6 + front;
                }
                int back = yLo >= zLo && yLo >= xLo ? DOWN : (zLo >= xLo ? NORTH : WEST);
                if (part.textures[back] != null) {
                    hitDepth[hits] = enter;
                    hitKey[hits++] = i * 6 + back;
                }
            }
            if (quads.length > 0) {
                double[] origin = {q0x, q0y, q0z};
                double[] direction = {dx, dy, dz};
                for (int j = 0; j < quads.length; j++) {
                    double depth = quads[j].hit(origin, direction, uv);
                    if (!Double.isNaN(depth)) {
                        quadColor[j] = quads[j].color(uv, quadLevel[j][(int) uv[2]]);
                        hitDepth[hits] = depth;
                        hitKey[hits++] = count * 6 + j;
                    }
                }
            }
            if (hits == 0) {
                return 0;
            }
            sortNearestFirst(hits);

            // Walk from the nearest surface to the farthest; stop at the first opaque texel.
            int layers = 0;
            for (int h = 0; h < hits; h++) {
                int color = hitKey[h] >= count * 6 ? quadColor[hitKey[h] - count * 6]
                    : texel(hitKey[h] / 6, hitKey[h] % 6, q0x + hitDepth[h] * dx, q0y + hitDepth[h] * dy,
                        q0z + hitDepth[h] * dz);
                int alpha = color >>> 24;
                if (alpha < MIN_ALPHA) {
                    continue;
                }
                colors[layers++] = color;
                if (alpha == 255) {
                    break;
                }
            }
            int out = 0;
            for (int i = layers - 1; i >= 0; i--) {
                out = Canvas.over(out, colors[i]);
            }
            return out;
        }

        /** Orders the hits by depth, nearest to the viewer first, later boxes first when equally deep. */
        private void sortNearestFirst(int hits) {
            for (int i = 1; i < hits; i++) {
                double depth = hitDepth[i];
                int key = hitKey[i];
                int j = i - 1;
                while (j >= 0 && (hitDepth[j] < depth || (hitDepth[j] == depth && hitKey[j] < key))) {
                    hitDepth[j + 1] = hitDepth[j];
                    hitKey[j + 1] = hitKey[j];
                    j--;
                }
                hitDepth[j + 1] = depth;
                hitKey[j + 1] = key;
            }
        }

        /** The lit color of a face at a point of block space on it. */
        private int texel(int index, int face, double qx, double qy, double qz) {
            Part part = parts[index];
            double width = part.x1 - part.x0;
            double height = part.y1 - part.y0;
            double depth = part.z1 - part.z0;
            // The position across (left to right as seen from outside) and down the face, 0..1.
            double across;
            double down;
            double u0;
            double u1;
            double v0;
            double v1;
            switch (face) {
                case UP:
                case DOWN:
                    across = (qx - part.x0) / width;
                    down = (qz - part.z0) / depth;
                    u0 = part.x0;
                    u1 = part.x1;
                    v0 = part.z0;
                    v1 = part.z1;
                    break;
                case SOUTH:
                    across = (qx - part.x0) / width;
                    down = (part.y1 - qy) / height;
                    u0 = part.x0;
                    u1 = part.x1;
                    v0 = 1.0 - part.y1;
                    v1 = 1.0 - part.y0;
                    break;
                case NORTH:
                    across = (part.x1 - qx) / width;
                    down = (part.y1 - qy) / height;
                    u0 = part.x0;
                    u1 = part.x1;
                    v0 = 1.0 - part.y1;
                    v1 = 1.0 - part.y0;
                    break;
                case EAST:
                    across = (part.z1 - qz) / depth;
                    down = (part.y1 - qy) / height;
                    u0 = part.z0;
                    u1 = part.z1;
                    v0 = 1.0 - part.y1;
                    v1 = 1.0 - part.y0;
                    break;
                default: // WEST
                    across = (qz - part.z0) / depth;
                    down = (part.y1 - qy) / height;
                    u0 = part.z0;
                    u1 = part.z1;
                    v0 = 1.0 - part.y1;
                    v1 = 1.0 - part.y0;
                    break;
            }
            double[] crop = part.crops[face];
            if (crop != null) {
                u0 = crop[0];
                v0 = crop[1];
                u1 = crop[2];
                v1 = crop[3];
            }
            across = Math.max(0.0, Math.min(BELOW_ONE, across));
            down = Math.max(0.0, Math.min(BELOW_ONE, down));
            int color = part.textures[face].sample(u0 + across * (u1 - u0), v0 + down * (v1 - v0));
            return (color >>> 24) < MIN_ALPHA ? 0 : Canvas.shade(color, LIGHT[face]);
        }
    }
}
