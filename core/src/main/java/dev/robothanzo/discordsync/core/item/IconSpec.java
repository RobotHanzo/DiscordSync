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
        CUBE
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

        private Layer(String[] candidates, int tint) {
            this(candidates, tint, 1, 1, 0);
        }

        private Layer(String[] candidates, int tint, int columns, int rows, int tile) {
            this.candidates = Collections.unmodifiableList(new ArrayList<String>(Arrays.asList(candidates)));
            this.tint = tint;
            this.columns = columns;
            this.rows = rows;
            this.tile = tile;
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
            return columns == 1 && rows == 1 ? color : color + " (" + columns + "x" + rows + " tile " + tile + ")";
        }
    }

    private static final IconSpec NONE = new IconSpec(Kind.NONE, Collections.<List<Layer>>emptyList(), 1.0);

    private final Kind kind;
    private final List<List<Layer>> faces;
    private final double cubeHeight;
    private final List<Layer> fallback;
    private final boolean fallbackFirst;

    private IconSpec(Kind kind, List<List<Layer>> faces, double cubeHeight) {
        this(kind, faces, cubeHeight, Collections.<Layer>emptyList(), false);
    }

    private IconSpec(Kind kind, List<List<Layer>> faces, double cubeHeight, List<Layer> fallback,
                     boolean fallbackFirst) {
        this.kind = kind;
        this.faces = faces;
        this.cubeHeight = cubeHeight;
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

    private static List<Layer> copy(Layer[] layers) {
        return Collections.unmodifiableList(new ArrayList<Layer>(Arrays.asList(layers)));
    }

    public Kind kind() {
        return kind;
    }

    /** One list of layers for a sprite; top, left and right for a cube. */
    public List<List<Layer>> faces() {
        return faces;
    }

    public double cubeHeight() {
        return cubeHeight;
    }

    /** An inventory sprite used when the ordinary layers cannot be drawn. */
    public IconSpec withFallback(Layer sprite) {
        return new IconSpec(kind, faces, cubeHeight, Collections.singletonList(sprite), fallbackFirst);
    }

    /**
     * Draws the fallback sprite in preference to the layers whenever it exists, and the layers only when it does not.
     * For items whose real picture is made by the game client's own renderer: the layers are then a rough stand-in
     * that must not win over the exact sprite.
     */
    public IconSpec preferringFallback() {
        return new IconSpec(kind, faces, cubeHeight, fallback, true);
    }

    public List<Layer> fallback() {
        return fallback;
    }

    /** Whether the fallback sprite is tried before the layers (see {@link #preferringFallback()}). */
    public boolean fallbackFirst() {
        return fallbackFirst;
    }

    @Override
    public String toString() {
        return kind + "" + faces + (kind == Kind.CUBE ? "@" + cubeHeight : "");
    }
}
