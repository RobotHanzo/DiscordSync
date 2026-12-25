package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.item.IconSpec.Quad;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The shapes of ForgeMultipart's ({@link #forgePart}) and ExtraUtilities' microblocks as {@linkplain IconSpec.Kind#MODEL box models}, from the faces of the block
 * a microblock is cut from. Nothing in here touches Minecraft, so the geometry can be tested on its own.
 *
 * <p>The numbers are those of the mod's own inventory renderer ({@code com.rwtema.extrautils.multipart.microblock},
 * {@code IMicroBlock.renderItem}), which draws a few {@code Cuboid6}s through ForgeMultipart's
 * {@code MicroblockRender.renderCuboid} with {@code material.renderMicroFace}; the item's damage value picks the shape
 * ({@code IMicroBlock.getMetadata}) and the inventory transform is the one of a vanilla block item
 * ({@code glTranslatef(-0.5, -0.5, -0.5)} after the usual scale and tilt), which is {@link IconSpec.Transform#DEFAULT}:
 * <ul>
 *   <li>{@link #PIPE_JACKET} (0): the box {@code (0.2, 0.25, 0.25)-(0.8, 0.75, 0.75)} and, 0.0005 beyond its east end, a
 *       patch of white wool {@code (0.1995, 0.4, 0.4)-(0.8005, 0.6, 0.6)}, where a pipe would come out (the same patch on
 *       the west end is never seen);</li>
 *   <li>{@link #FENCE} (1): the post {@code (0.375, 0, 0.375)-(0.625, 1, 0.625)} and, towards north and south, two bars each
 *       ({@code y 0.75..0.9375} and {@code 0.375..0.5625}, {@code x 0.4375..0.5625}, {@code z 0..0.375} and
 *       {@code 0.625..1});</li>
 *   <li>{@link #WALL} (2): the post {@code (0.25, 0, 0.25)-(0.75, 1, 0.75)} and the north and south arms
 *       {@code (0.3125, 0, 0)-(0.6875, 0.8125, 0.25)} and {@code (0.3125, 0, 0.75)-(0.6875, 0.8125, 1)};</li>
 *   <li>{@link #SPHERE} (3): a faceted barrel, which boxes cannot make: see {@link #sphere}.</li>
 * </ul>
 *
 * <p>Only the three faces that look towards the viewer are given layers (up, south, east): the game culls the others, so
 * a host with transparent texels (glass, leaves) shows the sky behind it, not the unseen faces. The server cannot ask a
 * block for its icons, so the host faces are the ones its inventory icon already has: the top, the south face (left) and
 * the east face (right).
 *
 * <p>The core lights the faces of a box as the game's inventory does, so the faces of a block are passed on as they are.
 */
final class MicroblockModels {

    static final int PIPE_JACKET = 0;
    static final int FENCE = 1;
    static final int WALL = 2;
    static final int SPHERE = 3;

    /** White wool, which the pipe jacket shows where a pipe leaves it. */
    static final String WOOL = "minecraft:blocks/wool_colored_white";

    /** How a micro material treats the faces of its block. */
    enum Variant {
        /** Every face is the block's icon for that side, tinted by the block colour. */
        PLAIN,
        /**
         * {@code TopMicroMaterial} (mycelium): like {@link #PLAIN}, but a side texture is pinned to the top of the cuboid
         * instead of being cut from the block's own height.
         */
        PINNED_SIDES,
        /**
         * {@code GrassMicroMaterial}: the top is the tinted grass, the sides are the plain side icon plus a tinted fringe
         * overlay pinned to the top of the cuboid.
         */
        GRASS
    }

    // ------------------------------------------------------------------ the faces of the host

    /** The icon layers of the faces of the block a microblock is cut from, as a cube icon has them. */
    static final class Host {
        final List<Layer> top;
        final List<Layer> left;
        final List<Layer> right;
        final Variant variant;

        Host(List<Layer> top, List<Layer> left, List<Layer> right, Variant variant) {
            this.top = Collections.unmodifiableList(new ArrayList<Layer>(top));
            this.left = Collections.unmodifiableList(new ArrayList<Layer>(left));
            this.right = Collections.unmodifiableList(new ArrayList<Layer>(right));
            this.variant = variant;
        }

        /**
         * The faces of a block's inventory icon: a cube gives its three faces, a flat icon (a block drawn as a sprite) the
         * same layers on all of them; {@code null} for anything else, whose faces cannot be told.
         */
        static Host of(IconSpec icon, Variant variant) {
            if (icon == null) {
                return null;
            }
            if (icon.kind() == IconSpec.Kind.CUBE && icon.faces().size() == 3) {
                return nonEmpty(icon.faces().get(0), icon.faces().get(1), icon.faces().get(2), variant);
            }
            if (icon.kind() == IconSpec.Kind.SPRITE && icon.faces().size() == 1) {
                List<Layer> sprite = icon.faces().get(0);
                return nonEmpty(sprite, sprite, sprite, variant);
            }
            return null;
        }

        private static Host nonEmpty(List<Layer> top, List<Layer> left, List<Layer> right, Variant variant) {
            return top.isEmpty() || left.isEmpty() || right.isEmpty() ? null : new Host(top, left, right, variant);
        }

        /** The same faces with every layer's tint replaced by {@code rgb} (a micro material with a colour of its own). */
        Host recoloured(int rgb) {
            return new Host(recolour(top, rgb), recolour(left, rgb), recolour(right, rgb), variant);
        }

        /**
         * The same faces with the colour multiplier the microblock itself puts on a block: the layers that were tinted
         * with a colour (not a grey) get {@code rgb}, or no tint with a negative {@code rgb}, which is what a block that
         * has no multiplier of its own comes out as. A microblock never uses the colour a block's item icon has
         * ({@code getRenderColor(meta)}) but the block's own {@code getBlockColor()}, the same for every meta.
         */
        Host withBlockColour(int rgb) {
            return new Host(blockColour(top, rgb), blockColour(left, rgb), blockColour(right, rgb), variant);
        }

        /** Whether any layer of any face carries a colour tint (a tint that is not a grey). */
        boolean coloured() {
            return hasColour(top) || hasColour(left) || hasColour(right);
        }

        @Override
        public String toString() {
            return "host(top=" + top + ", left=" + left + ", right=" + right + ", " + variant + ")";
        }
    }

    private MicroblockModels() {
    }

    /** Whether an item damage value is one of the four shapes. */
    static boolean isShape(int damage) {
        return damage >= PIPE_JACKET && damage <= SPHERE;
    }

    /** The model of a shape drawn with a host's faces, or {@code null} for an unknown shape or a host without faces. */
    static IconSpec model(int shape, Host host) {
        if (host == null) {
            return null;
        }
        if (shape == SPHERE) {
            return IconSpec.model(Collections.<Box>emptyList()).withQuads(sphere(host));
        }
        List<Box> boxes = new ArrayList<Box>();
        switch (shape) {
            case PIPE_JACKET:
                pipeJacket(boxes, host);
                break;
            case FENCE:
                fence(boxes, host);
                break;
            case WALL:
                wall(boxes, host);
                break;
            default:
                return null;
        }
        return IconSpec.model(boxes);
    }

    // ------------------------------------------------------------------ ForgeMultipart's own parts

    /** The kinds of part, the high byte of the item damage of {@code ForgeMicroblock:microblock}. */
    static final int FACE = 0;
    static final int HOLLOW_FACE = 1;
    static final int CORNER = 2;
    static final int EDGE = 3;

    /** Whether an item damage value is a ForgeMultipart part: a known kind and a thickness of 1, 2 or 4 eighths. */
    static boolean isForgePart(int damage) {
        int size = damage & 0xFF;
        return damage >= 0 && damage >> 8 <= EDGE && (size == 1 || size == 2 || size == 4);
    }

    /**
     * A part as its item shows it, centred in the block: a cover, panel or slab is a plate that many eighths thick, the
     * hollow kind has a hole of half the width in it, a corner is a cube and an edge a post of that many eighths across.
     * The mod only moves the part to the middle, so its faces are still cut from where the item's part sits: a plate at
     * the south side, a corner in the lower north-west one, an edge up the north-west one.
     */
    static IconSpec forgePart(int damage, Host host) {
        if (host == null || !isForgePart(damage)) {
            return null;
        }
        double size = (damage & 0xFF) / 8.0;
        double lo = 0.5 - size / 2;
        double hi = 0.5 + size / 2;
        List<Box> boxes = new ArrayList<Box>();
        double south = 1 - size - lo;
        switch (damage >> 8) {
            case FACE:
                skin(boxes, host, 0, 0, lo, 1, 1, hi, 0, 0, south);
                break;
            case HOLLOW_FACE:
                skin(boxes, host, 0, 0, lo, 1, 0.25, hi, 0, 0, south);
                skin(boxes, host, 0, 0.75, lo, 1, 1, hi, 0, 0, south);
                skin(boxes, host, 0, 0.25, lo, 0.25, 0.75, hi, 0, 0, south);
                skin(boxes, host, 0.75, 0.25, lo, 1, 0.75, hi, 0, 0, south);
                break;
            case CORNER:
                skin(boxes, host, lo, lo, lo, hi, hi, hi, -lo, -lo, -lo);
                break;
            default:
                skin(boxes, host, lo, 0, lo, hi, 1, hi, -lo, 0, -lo);
        }
        return IconSpec.model(boxes);
    }

    // ------------------------------------------------------------------ the cuboids of the mod

    /** {@code PartPipeJacket.renderItem}. */
    private static void pipeJacket(List<Box> out, Host host) {
        skin(out, host, 0.2, 0.25, 0.25, 0.8, 0.75, 0.75);
        // The wool is drawn with the faces 0..3 (down, up, north, south) masked: only the two ends are left, and the
        // west one faces away.
        out.add(Box.of(0.1995, 0.4, 0.4, 0.8005, 0.6, 0.6).face(Face.EAST, Collections.singletonList(Layer.of(WOOL))));
    }

    /** {@code PartFence.renderItem}: partCuboids[0], renderCuboids1[2], [3], renderCuboids2[2], [3]. */
    private static void fence(List<Box> out, Host host) {
        skin(out, host, 0.375, 0.0, 0.375, 0.625, 1.0, 0.625);
        skin(out, host, 0.4375, 0.75, 0.0, 0.5625, 0.9375, 0.375);
        skin(out, host, 0.4375, 0.75, 0.625, 0.5625, 0.9375, 1.0);
        skin(out, host, 0.4375, 0.375, 0.0, 0.5625, 0.5625, 0.375);
        skin(out, host, 0.4375, 0.375, 0.625, 0.5625, 0.5625, 1.0);
    }

    /** {@code PartWall.renderItem}: partCuboids[0], renderCuboids1[2], [3]. */
    private static void wall(List<Box> out, Host host) {
        skin(out, host, 0.25, 0.0, 0.25, 0.75, 1.0, 0.75);
        skin(out, host, 0.3125, 0.0, 0.0, 0.6875, 0.8125, 0.25);
        skin(out, host, 0.3125, 0.0, 0.75, 0.6875, 0.8125, 1.0);
    }

    // ------------------------------------------------------------------ the sphere

    /** Radius of the sphere (PartSphere.r). */
    private static final double RADIUS = 0.375;
    /** The squash of its poles (PartSphere.h): the flat caps start at h / 2 of the radius. */
    private static final double SQUASH = 1.35;
    /** The axes of a patch: out of it, along its texture from right to left, and up. */
    private static final int[][] SOUTH_PATCH = {{0, 0, 1}, {-1, 0, 0}, {0, 1, 0}};
    private static final int[][] EAST_PATCH = {{1, 0, 0}, {0, 0, 1}, {0, 1, 0}};
    private static final int[][] TOP_CAP = {{0, 1, 0}, {0, 0, -1}, {1, 0, 0}};

    /**
     * {@code PartSphere.renderItem}: a barrel with a shallow eight-sided cap. The viewer sees the cap (the host's top)
     * and the two by two facets of the south and east patches (its left and right faces), each lit flat: the top as up,
     * the south as south, and the east one as west, which is a mix-up of the mod's own. Which way each picture lies on
     * its patch is as the captured pictures of the items show it.
     */
    private static List<Quad> sphere(Host host) {
        List<Quad> quads = new ArrayList<Quad>();
        for (int i = 0; i < 8; i++) {
            double u = i / 8.0;
            facet(quads, Face.UP, host.top, capCorner(u, 0), capCorner(u, 1), capCorner(u + 0.125, 1),
                capCorner(u + 0.125, 0));
        }
        for (int i = 0; i < 4; i++) {
            double u = (i & 1) * 0.5;
            double v = (i >> 1) * 0.5;
            facet(quads, Face.SOUTH, host.left, sideCorner(SOUTH_PATCH, u + 0.5, v),
                sideCorner(SOUTH_PATCH, u + 0.5, v + 0.5), sideCorner(SOUTH_PATCH, u, v + 0.5),
                sideCorner(SOUTH_PATCH, u, v));
            facet(quads, Face.WEST, host.right, sideCorner(EAST_PATCH, u + 0.5, v),
                sideCorner(EAST_PATCH, u + 0.5, v + 0.5), sideCorner(EAST_PATCH, u, v + 0.5),
                sideCorner(EAST_PATCH, u, v));
        }
        return quads;
    }

    private static double[] sideCorner(int[][] patch, double u, double v) {
        double y = (v - 0.5) * SQUASH;
        double across = Math.sin((u - 0.5) * Math.PI / 2) * Math.sqrt(1 - y * y);
        double out = Math.sqrt(Math.max(0, 1 - across * across - y * y));
        return corner(patch, out, across, y, 1 - u, 1 - v);
    }

    /** A point of the cap: {@code turn} of the way round, {@code reach} 0 for the pole and 1 for the rim. */
    private static double[] capCorner(double turn, double reach) {
        double p = Math.cos(2 * Math.PI * turn) * reach;
        double q = Math.sin(2 * Math.PI * turn) * reach;
        // the texture is a square: its picture of the circle is stretched out to the corners
        double slope = Math.abs(p) < 1e-12 || Math.abs(q) < 1e-12 ? 0 : Math.min(Math.abs(p / q), Math.abs(q / p));
        double stretch = Math.sqrt(1 + slope * slope);
        double rim = Math.sqrt(1 - SQUASH * SQUASH / 4);
        double across = p * rim;
        double along = q * rim;
        return corner(TOP_CAP, Math.sqrt(1 - across * across - along * along), across, along, (1 + stretch * p) / 2,
            (1 - stretch * q) / 2);
    }

    private static double[] corner(int[][] axes, double a, double b, double c, double u, double v) {
        double[] corner = {0.5, 0.5, 0.5, u, v};
        for (int i = 0; i < 3; i++) {
            corner[i] += RADIUS * (axes[0][i] * a + axes[1][i] * b + axes[2][i] * c);
        }
        return corner;
    }

    /** Adds a facet of the sphere if its outside faces the viewer, as the game culls the others. */
    private static void facet(List<Quad> out, Face light, List<Layer> layers, double[]... c) {
        double[] one = {c[2][0] - c[0][0], c[2][1] - c[0][1], c[2][2] - c[0][2]};
        double[] other = {c[3][0] - c[1][0], c[3][1] - c[1][1], c[3][2] - c[1][2]};
        double[] normal = {one[1] * other[2] - one[2] * other[1], one[2] * other[0] - one[0] * other[2],
            one[0] * other[1] - one[1] * other[0]};
        double outwards = 0;
        double towardsViewer = 0;
        double[] view = {Math.sqrt(0.375), 0.5, Math.sqrt(0.375)};
        for (int i = 0; i < 3; i++) {
            outwards += normal[i] * (c[0][i] + c[1][i] + c[2][i] + c[3][i] - 2);
            towardsViewer += normal[i] * view[i];
        }
        if (outwards * towardsViewer > 0) {
            out.add(Quad.of(light, layers, c));
        }
    }

    // ------------------------------------------------------------------ one cuboid with a host's faces

    /**
     * {@code MicroblockRender.renderCuboid(.., faces = 0)} of a cuboid with the host's faces: the host's top on the top,
     * its left face on the south and its right face on the east (the faces seen from the viewer).
     */
    private static void skin(List<Box> out, Host host, double x0, double y0, double z0, double x1, double y1,
                             double z1) {
        skin(out, host, x0, y0, z0, x1, y1, z1, 0, 0, 0);
    }

    /** As above, for a cuboid drawn {@code (dx, dy, dz)} away from where its faces are cut. */
    private static void skin(List<Box> out, Host host, double x0, double y0, double z0, double x1, double y1,
                             double z1, double dx, double dy, double dz) {
        switch (host.variant) {
            case GRASS: {
                Box base = Box.of(x0, y0, z0, x1, y1, z1).face(Face.UP, host.top)
                    .face(Face.SOUTH, baseLayers(host.left))
                    .face(Face.EAST, baseLayers(host.right));
                out.add(cut(base, dx, dy, dz));
                List<Layer> south = overlayLayers(host.left);
                List<Layer> east = overlayLayers(host.right);
                if (!south.isEmpty() || !east.isEmpty()) {
                    Box fringe = Box.of(x0, y0, z0, x1, y1, z1);
                    if (!south.isEmpty()) {
                        fringe = fringe.face(Face.SOUTH, south);
                    }
                    if (!east.isEmpty()) {
                        fringe = fringe.face(Face.EAST, east);
                    }
                    out.add(pinned(fringe, x0 + dx, y0, z0 + dz, x1 + dx, y1, z1 + dz));
                }
                return;
            }
            case PINNED_SIDES:
                out.add(pinned(cut(plain(host, x0, y0, z0, x1, y1, z1), dx, dy, dz),
                    x0 + dx, y0, z0 + dz, x1 + dx, y1, z1 + dz));
                return;
            default:
                out.add(cut(plain(host, x0, y0, z0, x1, y1, z1), dx, dy, dz));
        }
    }

    /**
     * ForgeMultipart's renderer cuts a face by where the cuboid is in the block: {@code u} is {@code x}, or
     * {@code 1 - z} on the east (which differs from a vanilla block off centre), {@code v} is {@code z} or {@code 1 - y}.
     */
    private static Box cut(Box box, double dx, double dy, double dz) {
        double x0 = box.x0() + dx;
        double x1 = box.x1() + dx;
        double z0 = box.z0() + dz;
        double z1 = box.z1() + dz;
        double top = 1 - box.y1() - dy;
        double bottom = 1 - box.y0() - dy;
        Box out = box;
        // only where it differs from the crop the core would take anyway
        if (dx != 0 || dz != 0) {
            out = out.uv(Face.UP, x0, z0, x1, z1);
        }
        if (dx != 0 || dy != 0) {
            out = out.uv(Face.SOUTH, x0, top, x1, bottom);
        }
        if (dy != 0 || dz != 0 || Math.abs(box.z0() + box.z1() - 1) > 1e-9) {
            out = out.uv(Face.EAST, 1 - z1, top, 1 - z0, bottom);
        }
        return out;
    }

    private static Box plain(Host host, double x0, double y0, double z0, double x1, double y1, double z1) {
        return Box.of(x0, y0, z0, x1, y1, z1).face(Face.UP, host.top)
            .face(Face.SOUTH, host.left).face(Face.EAST, host.right);
    }

    /** The side faces of a box cut from the top of the texture instead of from the height they have in the block. */
    private static Box pinned(Box box, double x0, double y0, double z0, double x1, double y1, double z1) {
        double v1 = y1 - y0;
        Box out = box;
        if (!box.layers(Face.SOUTH).isEmpty()) {
            out = out.uv(Face.SOUTH, x0, 0, x1, v1);
        }
        if (!box.layers(Face.EAST).isEmpty()) {
            out = out.uv(Face.EAST, 1 - z1, 0, 1 - z0, v1);
        }
        return out;
    }

    // ------------------------------------------------------------------ layers

    /** A grass side's untinted layers: the plain side picture. */
    private static List<Layer> baseLayers(List<Layer> side) {
        List<Layer> base = new ArrayList<Layer>();
        for (Layer layer : side) {
            if (!isColoured(layer)) {
                base.add(layer);
            }
        }
        return base.isEmpty() ? side.subList(0, 1) : base;
    }

    /** A grass side's tinted layers: the fringe that is coloured like the top. */
    private static List<Layer> overlayLayers(List<Layer> side) {
        List<Layer> overlay = new ArrayList<Layer>();
        for (Layer layer : side) {
            if (isColoured(layer)) {
                overlay.add(layer);
            }
        }
        return overlay;
    }

    /** Whether a layer is tinted with a colour, as against no tint or a grey (which only darkens). */
    private static boolean isColoured(Layer layer) {
        int tint = layer.tint();
        return tint >= 0 && !((tint >> 16 & 0xFF) == (tint >> 8 & 0xFF) && (tint >> 8 & 0xFF) == (tint & 0xFF));
    }

    private static boolean hasColour(List<Layer> layers) {
        for (Layer layer : layers) {
            if (isColoured(layer)) {
                return true;
            }
        }
        return false;
    }

    private static List<Layer> blockColour(List<Layer> layers, int rgb) {
        List<Layer> out = new ArrayList<Layer>();
        for (Layer layer : layers) {
            if (!isColoured(layer)) {
                out.add(layer);
            } else if (rgb < 0) {
                out.add(Layer.of(layer.candidates().toArray(new String[0])));
            } else {
                out.add(layer.withTint(rgb));
            }
        }
        return out;
    }

    private static List<Layer> recolour(List<Layer> layers, int rgb) {
        List<Layer> out = new ArrayList<Layer>();
        for (Layer layer : layers) {
            out.add(layer.withTint(rgb)); // a painted block's texture is greyed first, and stays so
        }
        return out;
    }
}
