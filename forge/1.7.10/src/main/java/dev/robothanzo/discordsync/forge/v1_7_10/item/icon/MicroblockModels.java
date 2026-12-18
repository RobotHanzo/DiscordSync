package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Box;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The shapes of ExtraUtilities' microblocks as {@linkplain IconSpec.Kind#MODEL box models}, from the faces of the block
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
 *   <li>{@link #SPHERE} (3): a faceted barrel, see {@link #sphere}.</li>
 * </ul>
 *
 * <p>Only the three faces that look towards the viewer are given layers (up, south, east): the game culls the others, so
 * a host with transparent texels (glass, leaves) shows the sky behind it, not the unseen faces. The server cannot ask a
 * block for its icons, so the host faces are the ones its inventory icon already has: the top, the south face (left) and
 * the east face (right).
 *
 * <h2>Shading</h2>
 * A block item is lit by the game's fixed fixture of two lights (ambient 0.4, 0.6 diffuse each, what
 * {@code RenderHelper.enableGUIStandardItemLighting} sets up), which makes a face looking up 1.32, south 0.637 and east
 * 0.435 times as bright as its colour (OpenGL clamps the lit colour of a vertex, not the factor, so a tinted top can come
 * out brighter than the texture's own grey); it was checked against the captured pictures to within 1 percent. That is
 * not the 1.0/0.8/0.6 of {@link dev.robothanzo.discordsync.core.render.BoxModelRenderer}, so each face's layers are
 * tinted with the ratio of the two. A white (untinted) layer cannot be made brighter than the renderer's own 1.0/0.6,
 * which is why a sphere's east patch (see {@link #sphere}) stays a little too dark on an untinted host.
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

    // ------------------------------------------------------------------ the light

    /** What {@code BoxModelRenderer} multiplies the up, south and east faces with. */
    private static final double UP_RENDERED = 1.0;
    private static final double SOUTH_RENDERED = 0.8;
    private static final double EAST_RENDERED = 0.6;

    /** What the game's inventory lighting makes of the up, south and east faces of a block item. */
    static final double UP_LIGHT = lighting(0, 1, 0);
    static final double SOUTH_LIGHT = lighting(0, 0, 1);
    static final double EAST_LIGHT = lighting(1, 0, 0);
    /** The lit factor of the lateral patch the sphere calls east, which the mod lights as the west one (its own mix-up). */
    static final double EAST_PATCH_LIGHT = lighting(-1, 0, 0);

    /**
     * The factor {@code RenderHelper.enableGUIStandardItemLighting} gives a surface of the given normal in block space,
     * seen through the inventory view (tilt 210 degrees around X, then -45 around Y, z mirrored). Light 0 shines from
     * {@code (0.2, 1, -0.7)} and light 1 from {@code (-0.2, 1, 0.7)}, both after the rotations the game sets them under
     * ({@code -30} around Y, {@code 165} around X); the ambient is 0.4 and each light adds 0.6 times the cosine. It can
     * come to more than 1.
     */
    static double lighting(double nx, double ny, double nz) {
        double[] normal = mirrorZ(rotateX(rotateY(new double[] {nx, ny, nz}, -45), 210));
        double sum = 0.4;
        for (double[] light : new double[][] {{0.2, 1.0, -0.7}, {-0.2, 1.0, 0.7}}) {
            double length = Math.sqrt(light[0] * light[0] + light[1] * light[1] + light[2] * light[2]);
            double[] eye = rotateY(rotateX(new double[] {light[0] / length, light[1] / length, light[2] / length}, 165), -30);
            double normalLength = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
            double cos = (normal[0] * eye[0] + normal[1] * eye[1] + normal[2] * eye[2]) / normalLength;
            sum += 0.6 * Math.max(0.0, cos);
        }
        return sum;
    }

    private static double[] rotateX(double[] v, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        return new double[] {v[0], c * v[1] - s * v[2], s * v[1] + c * v[2]};
    }

    private static double[] rotateY(double[] v, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        return new double[] {c * v[0] + s * v[2], v[1], -s * v[0] + c * v[2]};
    }

    private static double[] mirrorZ(double[] v) {
        return new double[] {v[0], v[1], -v[2]};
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

        List<Layer> litUp(List<Layer> layers) {
            return shade(layers, UP_LIGHT / UP_RENDERED);
        }

        List<Layer> litSouth(List<Layer> layers) {
            return shade(layers, SOUTH_LIGHT / SOUTH_RENDERED);
        }

        List<Layer> litEast(List<Layer> layers) {
            return shade(layers, EAST_LIGHT / EAST_RENDERED);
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
            case SPHERE:
                sphere(boxes, host);
                break;
            default:
                return null;
        }
        return IconSpec.model(boxes);
    }

    // ------------------------------------------------------------------ the cuboids of the mod

    /** {@code PartPipeJacket.renderItem}. */
    private static void pipeJacket(List<Box> out, Host host) {
        skin(out, host, 0.2, 0.25, 0.25, 0.8, 0.75, 0.75);
        // The wool is drawn with the faces 0..3 (down, up, north, south) masked: only the two ends are left, and the
        // west one faces away.
        List<Layer> wool = shade(Collections.singletonList(Layer.of(WOOL)), EAST_LIGHT / EAST_RENDERED);
        out.add(Box.of(0.1995, 0.4, 0.4, 0.8005, 0.6, 0.6).face(Face.EAST, wool));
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
    /** The squash of its poles (PartSphere.h): the rings sit at +-h/2 of the radius. */
    private static final double SQUASH = 1.35;
    /** Half the height of the shape: the rows of facets stop at {@code h / 2 * r}. */
    static final double HALF_HEIGHT = RADIUS * SQUASH / 2.0;
    /** Circumradius of the horizontal octagon at the equator and at the two flat caps. */
    static final double EQUATOR_RADIUS = RADIUS;
    static final double CAP_RADIUS = RADIUS * Math.sqrt(1.0 - SQUASH * SQUASH / 4.0);
    /**
     * The arms of a slice that fill the octagon's corners that the square leaves out: a bar of half-width
     * {@link #ARM_HALF_WIDTH} of the radius reaching {@link #ARM_REACH} of it, which is as far out as the octagon's edge
     * is on average along the bar.
     */
    static final double ARM_HALF_WIDTH = 0.38;
    static final double ARM_REACH = 0.92;
    /** Slabs per half of the barrel; the mod's own number of facet rows is 2 per half. */
    static final int SLABS_PER_HALF = 4;

    /**
     * {@code PartSphere.renderItem}: a barrel of eight-sided slices (circumradius {@link #CAP_RADIUS} at the flat top and
     * bottom, {@link #EQUATOR_RADIUS} at the equator, linear in between) with a flat octagonal cap at each end. A box
     * cannot be an octagon, so each horizontal slice becomes a square through four of the octagon's vertices plus a bar on
     * every axis out to {@link #ARM_REACH} of the radius; the slices are {@link #SLABS_PER_HALF} per half. Each slice
     * shows the whole of the host's side texture across the width of the facet it stands for, and the squashed height of
     * the whole facet row across the whole shape, as the mod maps it.
     *
     * <p>The mod lights each of its four lateral patches with one normal (and the patch it calls east with the normal of
     * west, a mix-up of its own), so the surface is flat-shaded: {@link #SOUTH_LIGHT} and {@link #EAST_PATCH_LIGHT}.
     * The treads of the upper half's staircase, which a smooth surface would not have, are drawn with the side texture
     * and the mean of the two.
     */
    private static void sphere(List<Box> out, Host host) {
        int slabs = 2 * SLABS_PER_HALF;
        double slab = 2.0 * HALF_HEIGHT / slabs;
        List<Layer> south = shade(host.left, SOUTH_LIGHT / SOUTH_RENDERED);
        List<Layer> east = shade(host.right, EAST_PATCH_LIGHT / EAST_RENDERED);
        List<Layer> tread = shade(host.left, (SOUTH_LIGHT + EAST_PATCH_LIGHT) / 2.0);
        List<Layer> cap = host.litUp(host.top);
        for (int i = 0; i < slabs; i++) {
            double y0 = 0.5 - HALF_HEIGHT + i * slab;
            double y1 = y0 + slab;
            double mid = (y0 + y1) / 2.0 - 0.5;
            double radius = EQUATOR_RADIUS - (EQUATOR_RADIUS - CAP_RADIUS) * Math.abs(mid) / HALF_HEIGHT;
            double square = radius / Math.sqrt(2.0);
            double reach = radius * ARM_REACH;
            double bar = radius * ARM_HALF_WIDTH;
            // v of the side texture at the top and the bottom of this slice (v = 0 at the top of the shape)
            double v0 = (0.5 + HALF_HEIGHT - y1) / (2.0 * HALF_HEIGHT);
            double v1 = (0.5 + HALF_HEIGHT - y0) / (2.0 * HALF_HEIGHT);
            List<Layer> up = i == slabs - 1 ? cap : tread;
            sphereSlice(out, up, south, east, 0.5 - square, y0, 0.5 - square, 0.5 + square, y1, 0.5 + square, 0, 1, v0, v1);
            sphereSlice(out, up, south, east, 0.5 - reach, y0, 0.5 - bar, 0.5 + reach, y1, 0.5 + bar, 0.25, 0.75, v0, v1);
            sphereSlice(out, up, south, east, 0.5 - bar, y0, 0.5 - reach, 0.5 + bar, y1, 0.5 + reach, 0.25, 0.75, v0, v1);
        }
    }

    /**
     * One box of the sphere. {@code u0..u1} is the part of the side texture's width it shows (the centre bars show the
     * middle half), {@code v0..v1} the part of its height; its cap is the middle part of the top texture.
     */
    private static void sphereSlice(List<Box> out, List<Layer> up, List<Layer> south, List<Layer> east, double x0,
                                    double y0, double z0, double x1, double y1, double z1, double u0, double u1,
                                    double v0, double v1) {
        Box box = Box.of(x0, y0, z0, x1, y1, z1).face(Face.UP, up).face(Face.SOUTH, south).face(Face.EAST, east);
        // A face seen from outside shows the texture from left to right: south +X, east -Z.
        box = box.uv(Face.SOUTH, u0, v0, u1, v1).uv(Face.EAST, 1 - u0, v0, 1 - u1, v1);
        // The cap: the texture is stretched across the whole octagon. The bars show the part of it they cover.
        double w = CAP_RADIUS / Math.sqrt(2.0);
        double cu0 = Math.max(0, Math.min(1, 0.5 + (x0 - 0.5) / (2 * w)));
        double cu1 = Math.max(0, Math.min(1, 0.5 + (x1 - 0.5) / (2 * w)));
        double cv0 = Math.max(0, Math.min(1, 0.5 + (z0 - 0.5) / (2 * w)));
        double cv1 = Math.max(0, Math.min(1, 0.5 + (z1 - 0.5) / (2 * w)));
        out.add(box.uv(Face.UP, cu0, cv0, cu1, cv1));
    }

    // ------------------------------------------------------------------ one cuboid with a host's faces

    /**
     * {@code MicroblockRender.renderCuboid(.., faces = 0)} of a cuboid with the host's faces: the host's top on the top,
     * its left face on the south and its right face on the east (the faces seen from the viewer).
     */
    private static void skin(List<Box> out, Host host, double x0, double y0, double z0, double x1, double y1,
                             double z1) {
        switch (host.variant) {
            case GRASS: {
                Box base = Box.of(x0, y0, z0, x1, y1, z1).face(Face.UP, host.litUp(host.top))
                    .face(Face.SOUTH, host.litSouth(baseLayers(host.left)))
                    .face(Face.EAST, host.litEast(baseLayers(host.right)));
                out.add(base);
                List<Layer> south = overlayLayers(host.left);
                List<Layer> east = overlayLayers(host.right);
                if (!south.isEmpty() || !east.isEmpty()) {
                    Box fringe = Box.of(x0, y0, z0, x1, y1, z1);
                    if (!south.isEmpty()) {
                        fringe = fringe.face(Face.SOUTH, host.litSouth(south));
                    }
                    if (!east.isEmpty()) {
                        fringe = fringe.face(Face.EAST, host.litEast(east));
                    }
                    out.add(pinned(fringe, x0, y0, z0, x1, y1, z1));
                }
                return;
            }
            case PINNED_SIDES:
                out.add(pinned(plain(host, x0, y0, z0, x1, y1, z1), x0, y0, z0, x1, y1, z1));
                return;
            default:
                out.add(plain(host, x0, y0, z0, x1, y1, z1));
        }
    }

    private static Box plain(Host host, double x0, double y0, double z0, double x1, double y1, double z1) {
        return Box.of(x0, y0, z0, x1, y1, z1).face(Face.UP, host.litUp(host.top))
            .face(Face.SOUTH, host.litSouth(host.left)).face(Face.EAST, host.litEast(host.right));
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
                out.add(Layer.tinted(rgb, layer.candidates().toArray(new String[0])));
            }
        }
        return out;
    }

    private static List<Layer> recolour(List<Layer> layers, int rgb) {
        List<Layer> out = new ArrayList<Layer>();
        for (Layer layer : layers) {
            out.add(Layer.tinted(rgb, layer.candidates().toArray(new String[0])));
        }
        return out;
    }

    /**
     * Multiplies the tint of every layer by a factor (clamping each channel at 255, as OpenGL does with a lit colour), so
     * that the face comes out brighter or darker. An untinted layer counts as white.
     */
    static List<Layer> shade(List<Layer> layers, double factor) {
        if (Math.abs(factor - 1.0) < 0.0001) {
            return layers;
        }
        List<Layer> out = new ArrayList<Layer>();
        for (Layer layer : layers) {
            if (layer.columns() != 1 || layer.rows() != 1) {
                out.add(layer); // a tile of a sheet has no tint to scale
                continue;
            }
            int tint = layer.tint() < 0 ? 0xFFFFFF : layer.tint();
            int r = Math.min(255, (int) Math.round((tint >> 16 & 0xFF) * factor));
            int g = Math.min(255, (int) Math.round((tint >> 8 & 0xFF) * factor));
            int b = Math.min(255, (int) Math.round((tint & 0xFF) * factor));
            out.add(Layer.tinted(r << 16 | g << 8 | b, layer.candidates().toArray(new String[0])));
        }
        return Collections.unmodifiableList(out);
    }
}
