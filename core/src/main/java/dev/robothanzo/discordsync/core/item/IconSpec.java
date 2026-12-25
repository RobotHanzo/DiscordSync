package dev.robothanzo.discordsync.core.item;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * How an item's inventory icon is put together from textures. A platform works this out (it differs a lot between
 * Minecraft versions: flat sprites and block cubes in 1.7.10, item models later); the core only draws it.
 *
 * <p>A texture is named {@code domain:path}, for example {@code minecraft:items/apple}, which is the file
 * {@code assets/minecraft/textures/items/apple.png}.
 */
public final class IconSpec {

    /** What kind of picture this is. */
    public enum Kind {
        /** Nothing could be worked out; the item is shown without an icon. */
        NONE,
        /** One flat picture, like a tool or an item. */
        SPRITE,
        /** A block drawn as an isometric cube with a top, a left and a right face. */
        CUBE,
        /**
         * Any number of boxes, each with its own texture on each face, seen through the same isometric view as a
         * {@link #CUBE}: facades, posts, panels and everything else that is "a shape drawn with another block's
         * texture". See {@link Box} and {@link Transform}.
         */
        MODEL
    }

    /**
     * The six faces of a {@link Box}. {@code north} is {@code -Z}, {@code south} {@code +Z}, {@code west} {@code -X},
     * {@code east} {@code +X} and {@code up} {@code +Y}, as in Minecraft. The declaration order is Minecraft 1.7.10's
     * side numbering (0 down, 1 up, 2 north, 3 south, 4 west, 5 east), which {@link #index()} returns.
     *
     * <p>In the inventory view a block shows its top, its south face on the left and its east face on the right; the
     * other three faces are only ever seen through a transparent texel of a nearer face.
     */
    public enum Face {
        DOWN, UP, NORTH, SOUTH, WEST, EAST;

        /** Minecraft's side number of this face. */
        public int index() {
            return ordinal();
        }
    }

    /**
     * A rectangle of a face texture, in texture space ({@code 0..1}, {@code v} growing downwards), that replaces a
     * face's default cropping. {@code (u0, v0)} is the texture position drawn at the face's top left corner as seen from
     * outside the box (for {@link Face#UP} and {@link Face#DOWN}: the north-west corner, with {@code u} running east and
     * {@code v} running south), {@code (u1, v1)} the one drawn at the opposite corner. {@code u0 > u1} (or
     * {@code v0 > v1}) mirrors the picture.
     */
    public static final class Uv {
        private final double u0;
        private final double v0;
        private final double u1;
        private final double v1;

        private Uv(double u0, double v0, double u1, double v1) {
            this.u0 = u0;
            this.v0 = v0;
            this.u1 = u1;
            this.v1 = v1;
        }

        public static Uv of(double u0, double v0, double u1, double v1) {
            finite(u0, v0, u1, v1);
            return new Uv(u0, v0, u1, v1);
        }

        public double u0() {
            return u0;
        }

        public double v0() {
            return v0;
        }

        public double u1() {
            return u1;
        }

        public double v1() {
            return v1;
        }

        @Override
        public String toString() {
            return "uv(" + u0 + "," + v0 + ")-(" + u1 + "," + v1 + ")";
        }
    }

    /**
     * An axis-aligned box in block space, with a list of {@link Layer}s for each of its six faces. A face with no layers
     * is not drawn at all (a thin panel needs no bottom, a hollow frame no inside), a face that has layers is drawn
     * from the first one that resolves to a texture, tinted and stacked like any other icon face.
     *
     * <p><b>Bounds</b> are in block space: {@code x} runs west to east, {@code y} up and {@code z} north to south, and
     * the block itself is {@code 0..1} on every axis. The corners may be given in any order.
     *
     * <p><b>Texture mapping</b> is what 1.7.10's {@code RenderBlocks.renderFace*} does for a partial block: the texture
     * is <em>cropped to the extent of the box</em> on that face, not stretched. A box {@code x 0.25..0.75} shows the
     * middle half of the texture's width on its north, south and top faces, and a box {@code y 0..0.5} the bottom half of
     * a side texture. Seen from outside the box, {@code u} always runs to the right and {@code v} downwards, so the
     * north and east faces (whose right-hand side is {@code -X} and {@code -Z}) run against the axis. Use {@link #uv}
     * to replace the crop of one face.
     *
     * <p>Instances are immutable; every builder method returns a new box.
     */
    public static final class Box {
        private static final List<Layer> NO_LAYERS = Collections.emptyList();

        private final double x0;
        private final double y0;
        private final double z0;
        private final double x1;
        private final double y1;
        private final double z1;
        private final List<List<Layer>> layers; // by Face.index()
        private final List<Uv> uvs; // by Face.index(); null for the default crop

        private Box(double x0, double y0, double z0, double x1, double y1, double z1, List<List<Layer>> layers,
                    List<Uv> uvs) {
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.layers = Collections.unmodifiableList(layers);
            this.uvs = Collections.unmodifiableList(uvs);
        }

        /** A box between two opposite corners, with no face drawn yet. */
        public static Box of(double x0, double y0, double z0, double x1, double y1, double z1) {
            finite(x0, y0, z0, x1, y1, z1);
            List<List<Layer>> layers = new ArrayList<List<Layer>>();
            List<Uv> uvs = new ArrayList<Uv>();
            for (int i = 0; i < Face.values().length; i++) {
                layers.add(NO_LAYERS);
                uvs.add(null);
            }
            return new Box(Math.min(x0, x1), Math.min(y0, y1), Math.min(z0, z1), Math.max(x0, x1), Math.max(y0, y1),
                Math.max(z0, z1), layers, uvs);
        }

        /** The whole block, {@code 0..1} on every axis. */
        public static Box unit() {
            return of(0, 0, 0, 1, 1, 1);
        }

        public double x0() {
            return x0;
        }

        public double y0() {
            return y0;
        }

        public double z0() {
            return z0;
        }

        public double x1() {
            return x1;
        }

        public double y1() {
            return y1;
        }

        public double z1() {
            return z1;
        }

        /** The layers of a face, bottom first; empty when the face is not drawn. */
        public List<Layer> layers(Face face) {
            return layers.get(face.index());
        }

        /** The replacement crop of a face, or {@code null} for the default (see the class comment). */
        public Uv uv(Face face) {
            return uvs.get(face.index());
        }

        // -------------------------------------------------------------- builders

        /** Sets the layers of one face (an empty list clears it). */
        public Box face(Face face, List<Layer> faceLayers) {
            return with(face.index(), copyOf(faceLayers));
        }

        /** Sets the layers of one face (none clears it). */
        public Box face(Face face, Layer... faceLayers) {
            return with(face.index(), copyOf(Arrays.asList(faceLayers)));
        }

        /** The same layers on all six faces. */
        public Box all(Layer... faceLayers) {
            return all(Arrays.asList(faceLayers));
        }

        /** The same layers on all six faces. */
        public Box all(List<Layer> faceLayers) {
            List<Layer> shared = copyOf(faceLayers);
            return with(allIndices(), shared);
        }

        /** The same layers on the four vertical faces (north, south, west and east). */
        public Box sides(Layer... faceLayers) {
            return sides(Arrays.asList(faceLayers));
        }

        /** The same layers on the four vertical faces (north, south, west and east). */
        public Box sides(List<Layer> faceLayers) {
            List<Layer> shared = copyOf(faceLayers);
            return with(new int[] {Face.NORTH.index(), Face.SOUTH.index(), Face.WEST.index(), Face.EAST.index()},
                shared);
        }

        public Box top(Layer... faceLayers) {
            return face(Face.UP, faceLayers);
        }

        public Box bottom(Layer... faceLayers) {
            return face(Face.DOWN, faceLayers);
        }

        public Box north(Layer... faceLayers) {
            return face(Face.NORTH, faceLayers);
        }

        public Box south(Layer... faceLayers) {
            return face(Face.SOUTH, faceLayers);
        }

        public Box west(Layer... faceLayers) {
            return face(Face.WEST, faceLayers);
        }

        public Box east(Layer... faceLayers) {
            return face(Face.EAST, faceLayers);
        }

        /**
         * The three faces the inventory view shows, named as {@link IconSpec#cube} names them: the top, the left face
         * (south) and the right face (east). The other three faces are cleared.
         */
        public Box topLeftRight(List<Layer> top, List<Layer> left, List<Layer> right) {
            return of(x0, y0, z0, x1, y1, z1).withUvs(uvs).with(Face.UP.index(), copyOf(top))
                .with(Face.SOUTH.index(), copyOf(left)).with(Face.EAST.index(), copyOf(right));
        }

        /** One layer per visible face; see {@link #topLeftRight(List, List, List)}. */
        public Box topLeftRight(Layer top, Layer left, Layer right) {
            return topLeftRight(Collections.singletonList(top), Collections.singletonList(left),
                Collections.singletonList(right));
        }

        /** One layer per face; {@code null} leaves a face not drawn. */
        public Box faces(Layer down, Layer up, Layer north, Layer south, Layer west, Layer east) {
            Layer[] each = {down, up, north, south, west, east};
            Box box = this;
            for (int i = 0; i < each.length; i++) {
                box = box.with(i, each[i] == null ? NO_LAYERS : copyOf(Collections.singletonList(each[i])));
            }
            return box;
        }

        /** The same box with these faces not drawn. */
        public Box without(Face... removed) {
            Box box = this;
            for (Face face : removed) {
                box = box.with(face.index(), NO_LAYERS);
            }
            return box;
        }

        /** Replaces the crop of a face's texture; see {@link Uv}. */
        public Box uv(Face face, double u0, double v0, double u1, double v1) {
            List<Uv> changed = new ArrayList<Uv>(uvs);
            changed.set(face.index(), Uv.of(u0, v0, u1, v1));
            return new Box(x0, y0, z0, x1, y1, z1, new ArrayList<List<Layer>>(layers), changed);
        }

        private Box with(int face, List<Layer> faceLayers) {
            return with(new int[] {face}, faceLayers);
        }

        private Box with(int[] faces, List<Layer> faceLayers) {
            List<List<Layer>> changed = new ArrayList<List<Layer>>(layers);
            for (int face : faces) {
                changed.set(face, faceLayers);
            }
            return new Box(x0, y0, z0, x1, y1, z1, changed, new ArrayList<Uv>(uvs));
        }

        private Box withUvs(List<Uv> keep) {
            return new Box(x0, y0, z0, x1, y1, z1, new ArrayList<List<Layer>>(layers), new ArrayList<Uv>(keep));
        }

        private static int[] allIndices() {
            return new int[] {0, 1, 2, 3, 4, 5};
        }

        private static List<Layer> copyOf(List<Layer> faceLayers) {
            if (faceLayers.isEmpty()) {
                return NO_LAYERS;
            }
            List<Layer> copy = new ArrayList<Layer>(faceLayers);
            for (Layer layer : copy) {
                if (layer == null) {
                    throw new NullPointerException("layer");
                }
            }
            return Collections.unmodifiableList(copy);
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder("box(").append(x0).append(',').append(y0).append(',').append(z0)
                .append(")-(").append(x1).append(',').append(y1).append(',').append(z1).append(')');
            for (Face face : Face.values()) {
                List<Layer> faceLayers = layers.get(face.index());
                if (!faceLayers.isEmpty()) {
                    sb.append(' ').append(face).append('=').append(faceLayers);
                    Uv uv = uvs.get(face.index());
                    if (uv != null) {
                        sb.append(uv);
                    }
                }
            }
            return sb.toString();
        }
    }

    /**
     * Where a {@link Kind#MODEL}'s boxes are put before they are drawn: {@code p = scale * (q + (tx, ty, tz))}, with
     * {@code q} a point of block space (the boxes' own coordinates) and {@code p} the point the isometric view
     * projects. It is what a Minecraft item renderer does with {@code glScalef(scale)} followed by
     * {@code glTranslatef(tx, ty, tz)} after the inventory's own scale, tilt and turn, and the view is centred on the
     * origin of {@code p}, so the {@link #DEFAULT} (scale 1, translate {@code -0.5} on every axis) centres the unit block in
     * the slot exactly as vanilla block items are. BuildCraft's facade item uses scale 1.1 and translate
     * {@code (-0.3, -0.35, -0.7)}.
     */
    public static final class Transform {
        /** What vanilla block items get: the unit block, centred. */
        public static final Transform DEFAULT = new Transform(1.0, -0.5, -0.5, -0.5);

        private final double scale;
        private final double tx;
        private final double ty;
        private final double tz;

        private Transform(double scale, double tx, double ty, double tz) {
            this.scale = scale;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
        }

        /** @param scale how much larger than a vanilla block the model is drawn; must be positive */
        public static Transform of(double scale, double tx, double ty, double tz) {
            finite(scale, tx, ty, tz);
            if (scale <= 0) {
                throw new IllegalArgumentException("The model scale must be positive: " + scale);
            }
            return new Transform(scale, tx, ty, tz);
        }

        public double scale() {
            return scale;
        }

        public double tx() {
            return tx;
        }

        public double ty() {
            return ty;
        }

        public double tz() {
            return tz;
        }

        @Override
        public String toString() {
            return "scale " + scale + " translate (" + tx + "," + ty + "," + tz + ")";
        }
    }

    private static void finite(double... values) {
        for (double value : values) {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new IllegalArgumentException("Not a finite number: " + value);
            }
        }
    }

    /**
     * One texture of an icon, optionally tinted (leather armor, potions, spawn eggs, grass...). A layer can name
     * several candidate textures: modded blocks and items do not follow vanilla's naming, so a platform lists the
     * likely names and the first one that exists in the resource packs is drawn.
     */
    public static final class Layer {
        private final List<String> candidates;
        private final int tint;
        private final int columns;
        private final int rows;
        private final int tile;
        private final int turns;
        private final double greyGain;
        /** Bit 0: flipped left to right; bit 1: top to bottom. */
        private final int mirror;

        private Layer(String[] candidates, int tint) {
            this(candidates, tint, 1, 1, 0);
        }

        private Layer(String[] candidates, int tint, int columns, int rows, int tile) {
            this.candidates = Collections.unmodifiableList(new ArrayList<String>(Arrays.asList(candidates)));
            this.tint = tint;
            this.columns = columns;
            this.rows = rows;
            this.tile = tile;
            this.turns = 0;
            this.greyGain = 0;
            this.mirror = 0;
        }

        private Layer(Layer from, int tint, int turns, double greyGain, int mirror) {
            this.mirror = mirror;
            this.candidates = from.candidates;
            this.tint = tint;
            this.columns = from.columns;
            this.rows = from.rows;
            this.tile = from.tile;
            this.turns = turns;
            this.greyGain = greyGain;
        }

        /** An untinted layer; the first of the candidate textures that exists is used. */
        public static Layer of(String... candidates) {
            return new Layer(candidates, -1);
        }

        /** @param tint {@code 0xRRGGBB}; each pixel's color is multiplied by it */
        public static Layer tinted(int tint, String... candidates) {
            return new Layer(candidates, tint & 0xFFFFFF);
        }

        /** One tile of a texture sheet, numbered left-to-right and then top-to-bottom. */
        public static Layer tile(int columns, int rows, int tile, String... candidates) {
            if (columns < 1 || rows < 1 || tile < 0 || tile / columns >= rows) {
                throw new IllegalArgumentException("Tile index outside the texture sheet");
            }
            return new Layer(candidates, -1, columns, rows, tile);
        }

        /**
         * The same layer with its picture turned a number of quarter turns, counter-clockwise as the picture is seen:
         * after one, what was its right edge is its top edge. Turns add up.
         */
        public Layer turned(int quarters) {
            return new Layer(this, tint, (turns + quarters) & 3, greyGain, mirror);
        }

        /**
         * The same layer with its picture flipped, before any turn. Tinkers' shuriken is one blade drawn four times
         * this way.
         */
        public Layer mirrored(boolean leftToRight, boolean topToBottom) {
            return new Layer(this, tint, turns, greyGain, mirror ^ ((leftToRight ? 1 : 0) | (topToBottom ? 2 : 0)));
        }

        public boolean mirroredLeftToRight() {
            return (mirror & 1) != 0;
        }

        public boolean mirroredTopToBottom() {
            return (mirror & 2) != 0;
        }

        /**
         * The same layer with its picture made grey before any tint, the brightness stretched: the brightest opaque
         * texel is multiplied by {@code gain} (at most to white) and the darkest keeps its ratio to it. ExtraUtilities
         * makes the textures of its coloured blocks this way.
         */
        public Layer greyed(double gain) {
            if (!(gain > 0)) {
                throw new IllegalArgumentException("The gain must be positive: " + gain);
            }
            return new Layer(this, tint, turns, gain, mirror);
        }

        /** The same layer with another multiplier, {@code 0xRRGGBB}. */
        public Layer withTint(int rgb) {
            return new Layer(this, rgb & 0xFFFFFF, turns, greyGain, mirror);
        }

        /** The gain of {@link #greyed}, or {@code 0} when the picture keeps its colours. */
        public double greyGain() {
            return greyGain;
        }

        /** How many quarter turns the picture is turned by, 0 to 3 (see {@link #turned}). */
        public int turns() {
            return turns;
        }

        public int columns() {
            return columns;
        }

        public int rows() {
            return rows;
        }

        public int tile() {
            return tile;
        }

        /** The preferred texture. */
        public String texture() {
            return candidates.get(0);
        }

        /** Every texture to try, best first. */
        public List<String> candidates() {
            return candidates;
        }

        /** The multiplier as {@code 0xRRGGBB}, or {@code -1} when the texture is drawn as it is. */
        public int tint() {
            return tint;
        }

        @Override
        public String toString() {
            String names = candidates.size() == 1 ? candidates.get(0) : candidates.toString();
            String color = tint < 0 ? names : names + "#" + Integer.toHexString(tint);
            String cut = columns == 1 && rows == 1 ? color : color + " (" + columns + "x" + rows + " tile " + tile + ")";
            String flipped = mirror == 0 ? cut : cut + " mirrored " + mirror;
            String turned = turns == 0 ? flipped : flipped + " turned " + turns;
            return greyGain == 0 ? turned : turned + " grey";
        }
    }

    /**
     * A flat four-cornered surface of a {@link Kind#MODEL}, for shapes that boxes cannot make. It is drawn as the two
     * triangles {@code (0, 1, 2)} and {@code (0, 2, 3)}, from either side, and lit like a face of a box whichever way
     * it really leans.
     */
    public static final class Quad {
        private final double[] corners; // x, y, z, u, v of each corner
        private final Face light;
        private final List<Layer> layers;

        private Quad(double[] corners, Face light, List<Layer> layers) {
            this.corners = corners;
            this.light = light;
            this.layers = layers;
        }

        /**
         * @param light   the face whose lighting it gets, or {@code null} for one that glows: as bright as its texture
         * @param layers  its texture, bottom first
         * @param corners four of {@code {x, y, z, u, v}}: a point of block space and the texture position drawn there
         */
        public static Quad of(Face light, List<Layer> layers, double[]... corners) {
            if (corners.length != 4) {
                throw new IllegalArgumentException("A quad has four corners");
            }
            double[] flat = new double[20];
            for (int i = 0; i < 4; i++) {
                if (corners[i].length != 5) {
                    throw new IllegalArgumentException("A corner is x, y, z, u, v");
                }
                finite(corners[i]);
                System.arraycopy(corners[i], 0, flat, 5 * i, 5);
            }
            return new Quad(flat, light, Collections.unmodifiableList(new ArrayList<Layer>(layers)));
        }

        public Face light() {
            return light;
        }

        public List<Layer> layers() {
            return layers;
        }

        /** Corner {@code 0..3} as {@code {x, y, z, u, v}}. */
        public double[] corner(int index) {
            return Arrays.copyOfRange(corners, 5 * index, 5 * index + 5);
        }

        @Override
        public String toString() {
            return "quad " + light + Arrays.toString(corners) + layers;
        }
    }

    private static final IconSpec NONE = new IconSpec(Kind.NONE, Collections.<List<Layer>>emptyList(), 1.0);

    private final Kind kind;
    private final List<List<Layer>> faces;
    private final double cubeHeight;
    private final List<Box> boxes;
    private final List<Quad> quads;
    private final Transform transform;
    private final List<Layer> fallback;
    private final boolean fallbackFirst;
    private final String label;
    private final int exact;

    private IconSpec(Kind kind, List<List<Layer>> faces, double cubeHeight) {
        this(kind, faces, cubeHeight, Collections.<Box>emptyList(), Collections.<Quad>emptyList(), Transform.DEFAULT,
            Collections.<Layer>emptyList(), false, "", 0);
    }

    private IconSpec(Kind kind, List<List<Layer>> faces, double cubeHeight, List<Box> boxes, List<Quad> quads,
                     Transform transform, List<Layer> fallback, boolean fallbackFirst, String label,
                     int exact) {
        this.exact = exact;
        this.kind = kind;
        this.label = label;
        this.quads = quads;
        this.faces = faces;
        this.cubeHeight = cubeHeight;
        this.boxes = boxes;
        this.transform = transform;
        this.fallback = fallback;
        this.fallbackFirst = fallbackFirst;
    }

    public static IconSpec none() {
        return NONE;
    }

    /** A flat icon: the layers are drawn on top of each other, first one at the bottom. */
    public static IconSpec sprite(Layer... layers) {
        return new IconSpec(Kind.SPRITE, Collections.singletonList(copy(layers)), 1.0);
    }

    /**
     * A block cube. Each face can be made of several layers (grass sides have a tinted overlay).
     *
     * @param height how tall the block is, from 0 (flat) to 1 (a full block); slabs are 0.5
     */
    public static IconSpec cube(List<Layer> top, List<Layer> left, List<Layer> right, double height) {
        List<List<Layer>> faces = new ArrayList<List<Layer>>();
        faces.add(Collections.unmodifiableList(new ArrayList<Layer>(top)));
        faces.add(Collections.unmodifiableList(new ArrayList<Layer>(left)));
        faces.add(Collections.unmodifiableList(new ArrayList<Layer>(right)));
        return new IconSpec(Kind.CUBE, Collections.unmodifiableList(faces), Math.max(0.05, Math.min(1.0, height)));
    }

    /** A full cube with one layer per face. */
    public static IconSpec cube(Layer top, Layer left, Layer right) {
        return cube(Collections.singletonList(top), Collections.singletonList(left), Collections.singletonList(right), 1.0);
    }

    /**
     * A model made of boxes, drawn with the {@linkplain Transform#DEFAULT default transform}: the unit block is
     * centred in the slot like a vanilla block item. Boxes are depth-sorted per pixel, so their order does not matter
     * (except between two surfaces at exactly the same depth, where the later box wins).
     */
    public static IconSpec model(List<Box> boxes) {
        return model(boxes, Transform.DEFAULT);
    }

    /** A model made of boxes, put in place by {@code transform} before it is drawn. */
    public static IconSpec model(List<Box> boxes, Transform transform) {
        List<Box> copy = new ArrayList<Box>(boxes);
        for (Box box : copy) {
            if (box == null) {
                throw new NullPointerException("box");
            }
        }
        if (transform == null) {
            throw new NullPointerException("transform");
        }
        return new IconSpec(Kind.MODEL, Collections.<List<Layer>>emptyList(), 1.0, Collections.unmodifiableList(copy),
            Collections.<Quad>emptyList(), transform, Collections.<Layer>emptyList(), false, "", 0);
    }

    /** A model made of boxes, drawn with the default transform. */
    public static IconSpec model(Box... boxes) {
        return model(Arrays.asList(boxes));
    }

    private static List<Layer> copy(Layer[] layers) {
        return Collections.unmodifiableList(new ArrayList<Layer>(Arrays.asList(layers)));
    }

    public Kind kind() {
        return kind;
    }

    /** One list of layers for a sprite; top, left and right for a cube; empty for a model (see {@link #boxes()}). */
    public List<List<Layer>> faces() {
        return faces;
    }

    public double cubeHeight() {
        return cubeHeight;
    }

    /** The boxes of a {@link Kind#MODEL}; empty for every other kind. */
    public List<Box> boxes() {
        return boxes;
    }

    /** Where a {@link Kind#MODEL} is put; the {@linkplain Transform#DEFAULT default} for every other kind. */
    public Transform transform() {
        return transform;
    }

    /** The same model put in place by another transform. Only a {@link Kind#MODEL} has one. */
    public IconSpec withTransform(Transform changed) {
        if (kind != Kind.MODEL) {
            throw new IllegalStateException("Only a model has a transform, this is " + kind);
        }
        if (changed == null) {
            throw new NullPointerException("transform");
        }
        return new IconSpec(kind, faces, cubeHeight, boxes, quads, changed, fallback, fallbackFirst, label, exact);
    }

    /** The same model with these quads drawn along with its boxes. Only a {@link Kind#MODEL} has them. */
    public IconSpec withQuads(List<Quad> added) {
        if (kind != Kind.MODEL) {
            throw new IllegalStateException("Only a model has quads, this is " + kind);
        }
        return new IconSpec(kind, faces, cubeHeight, boxes,
            Collections.unmodifiableList(new ArrayList<Quad>(added)), transform, fallback, fallbackFirst, label, exact);
    }

    /** The quads of a {@link Kind#MODEL}; empty for every other kind. */
    public List<Quad> quads() {
        return quads;
    }

    /** An inventory sprite used when the ordinary layers cannot be drawn. */
    public IconSpec withFallback(Layer sprite) {
        return withFallback(sprite, 0);
    }

    /**
     * {@link #withFallback(Layer)} for a sprite whose first candidates are the client's picture of exactly this item
     * stack, data and all, and only the later ones a picture of a plainer one (see {@link #exactFallback()}).
     *
     * @param exactCandidates how many of the sprite's candidates are of exactly this stack
     */
    public IconSpec withFallback(Layer sprite, int exactCandidates) {
        if (exactCandidates < 0 || exactCandidates > sprite.candidates().size()) {
            throw new IllegalArgumentException("exact candidates: " + exactCandidates);
        }
        return new IconSpec(kind, faces, cubeHeight, boxes, quads, transform, Collections.singletonList(sprite),
            fallbackFirst, label, exactCandidates);
    }

    /**
     * The captured pictures of exactly this stack, as a sprite; empty when the fallback names none. Such a picture is
     * what the client showed, shimmer and all.
     */
    public List<Layer> exactFallback() {
        if (exact == 0) {
            return Collections.emptyList();
        }
        List<String> names = fallback.get(0).candidates().subList(0, exact);
        return Collections.singletonList(Layer.of(names.toArray(new String[0])));
    }

    /**
     * Draws the fallback sprite in preference to the layers whenever it exists, and the layers only when it does not.
     * For items whose real picture is made by the game client's own renderer: the layers are then a rough stand-in
     * that must not win over the exact sprite.
     */
    public IconSpec preferringFallback() {
        return new IconSpec(kind, faces, cubeHeight, boxes, quads, transform, fallback, true, label, exact);
    }

    public List<Layer> fallback() {
        return fallback;
    }

    /** Whether the fallback sprite is tried before the layers (see {@link #preferringFallback()}). */
    public boolean fallbackFirst() {
        return fallbackFirst;
    }

    /**
     * The same icon with a number the item's own renderer writes over its picture, such as how much ammunition is left.
     * It is not the stack size. It is written over the layers only: a captured sprite has it already.
     */
    public IconSpec withLabel(String text) {
        if (text == null) {
            throw new NullPointerException("text");
        }
        return new IconSpec(kind, faces, cubeHeight, boxes, quads, transform, fallback, fallbackFirst, text, exact);
    }

    /** What is written over the icon (see {@link #withLabel}); empty for nothing. */
    public String label() {
        return label;
    }

    @Override
    public String toString() {
        String written = label.isEmpty() ? "" : " \"" + label + "\"";
        if (kind == Kind.MODEL) {
            return kind + "" + boxes + (quads.isEmpty() ? "" : " " + quads) + "@" + transform + written;
        }
        return kind + "" + faces + (kind == Kind.CUBE ? "@" + cubeHeight : "") + written;
    }
}
