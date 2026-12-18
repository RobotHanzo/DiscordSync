package dev.robothanzo.discordsync.core.render;

import java.util.List;

/**
 * Draws a handful of textured boxes through the same isometric inventory view as {@link IsometricCube}, which is the
 * special case of one unit box with three faces. Every output sample casts an orthographic ray into the scene and takes
 * the texel of the nearest surface it meets; texels that are (nearly) transparent are skipped so the ray carries on to
 * whatever is behind them, which is what makes hollow frames, panels with holes and glass work. Like
 * {@link IsometricCube} it supersamples 2x2 per output pixel.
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
 * <p><b>Shading</b> is vanilla's: up 1.0, south 0.8 and east 0.6, as {@link IsometricCube}. The faces vanilla never
 * shows here get the factors the game uses for world blocks: down 0.5, north 0.8 (like south) and west 0.6 (like east).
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

    /** Texels with less alpha than this (out of 255) are skipped, so the ray goes on to the surface behind them. */
    static final int MIN_ALPHA = 8;

    private static final double[] LIGHT = {0.5, IsometricCube.TOP_LIGHT, 0.8, IsometricCube.LEFT_LIGHT, 0.6,
        IsometricCube.RIGHT_LIGHT};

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
        if (!(scale > 0) || Double.isInfinite(scale)) {
            throw new IllegalArgumentException("The model scale must be positive: " + scale);
        }
        if (Double.isNaN(tx + ty + tz) || Double.isInfinite(tx + ty + tz)) {
            throw new IllegalArgumentException("The model translation must be finite");
        }
        Scene scene = new Scene(parts, scale, tx, ty, tz);
        if (scene.count == 0) {
            return;
        }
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
                        int color = scene.colorAt(nx, ny);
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

    /** The boxes in the form the ray casting wants them, plus the scratch space of one render. */
    private static final class Scene {
        private final Part[] parts;
        private final double scale;
        private final double tx;
        private final double ty;
        private final double tz;
        private int count;
        private final double[] hitDepth;
        private final int[] hitKey;
        private final int[] colors;

        Scene(List<Part> all, double scale, double tx, double ty, double tz) {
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
            this.hitDepth = new double[2 * count];
            this.hitKey = new int[2 * count];
            this.colors = new int[2 * count];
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
            if (hits == 0) {
                return 0;
            }
            sortNearestFirst(hits);

            // Walk from the nearest surface to the farthest; stop at the first opaque texel.
            int layers = 0;
            for (int h = 0; h < hits; h++) {
                int color = texel(hitKey[h] / 6, hitKey[h] % 6, q0x + hitDepth[h] * dx, q0y + hitDepth[h] * dy,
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
