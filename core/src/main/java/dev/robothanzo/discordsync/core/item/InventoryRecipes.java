package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.BoxModelRenderer;
import dev.robothanzo.discordsync.core.render.Canvas;
import dev.robothanzo.discordsync.core.render.IsometricCube;
import dev.robothanzo.discordsync.core.render.Texture;
import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Draws inventory icons at run time from the recipes of the installed inventory icon pack, instead of from a captured
 * picture of each one.
 *
 * <p>A slim icon pack leaves out the pictures that are only a few textures put together (a GregTech machine is a
 * casing texture and an overlay on each of three faces) and carries {@value #ENTRY} instead: one line per item that
 * says which textures and tints make up the three faces the inventory picture shows. The game-specific code names such
 * an item's captured picture {@code discordsync:inventory/<base64url registry>/<meta>[-<nbt key>]}; when the pack has no
 * file for that name, a {@link TextureLibrary} that was given this synthesizer asks it, and the picture is drawn from
 * the recipe with the same {@link IsometricCube} (or {@link BoxModelRenderer}) view as any block. A file of the pack
 * always wins over a recipe for the same name, and a recipe whose textures are not there is a missing picture.
 *
 * <p><b>The file</b> is UTF-8 text, one recipe per line, four tab separated columns: {@code registry} (the item's
 * registry name, e.g. {@code gregtech:gt.blockmachines}), {@code meta} (an integer), {@code nbtKey} (empty for an
 * item without NBT, otherwise the key the capture names its files with: letters, digits, {@code _} and {@code -}) and
 * {@code spec}. Blank lines and lines starting with {@code #} are comments. Trailing whitespace is ignored. A line that
 * does not follow the format is skipped and reported once with its number; it never stops the rest of the file.
 *
 * <p>A {@code spec} is one of
 * <ul>
 * <li>{@code cube;<height>;<top>;<left>;<right>}: an isometric block; the height is {@code 1} for a full block, less for
 * slabs;</li>
 * <li>{@code sprite;<layers>}: one flat picture;</li>
 * <li>{@code box;<x0>,<y0>,<z0>,<x1>,<y1>,<z1>;<top>;<left>;<right>}: a single box ({@code 0..1} is the whole block,
 * {@code x} east, {@code y} up, {@code z} south), for thin things such as cables.</li>
 * </ul>
 * A face is its layers joined by {@code ,}, the bottom layer first; a layer is a texture or {@code <texture>#RRGGBB}
 * (every pixel multiplied by that color). A texture is {@code domain:blocks/<path>} or {@code domain:items/<path>}
 * (the name of the picture file without {@code assets/<domain>/textures/} and {@code .png}; an animated texture shows
 * its first frame), made of {@code A-Z a-z 0-9 _ . : / -}; {@code |} separates alternative names of the same layer, of
 * which the first one that exists is used. If the first layer of any face cannot be found the recipe draws nothing
 * (a face of only an overlay would be a wrong picture); a later layer that cannot be found is left out.
 *
 * <p><b>Orientation</b> (what GregTech's inventory renderer does, which is what the capture records): the cube of a
 * {@code cube} or {@code box} recipe is turned a quarter turn about the vertical axis from the view of an ordinary
 * block, so its {@code left} face is the west one and its {@code right} face the south one of the model, and the
 * {@code top} texture is drawn a quarter turn from {@link IsometricCube}'s own: texel (0, 0) is at the left corner of the
 * top rhombus, (1, 0) at the back corner, (0, 1) at the front one and (1, 1) at the right one. The left and right
 * textures are upright. A {@code box} is given in model space and is turned with the cube.
 *
 * <p><b>Lighting</b> is not part of a recipe. The view lights the faces 100, 80 and 60 % as for any block; GregTech's
 * inventory renderer lights them differently, so this scales each face by {@link #TOP_RELATIVE_LIGHT}, {@link #LEFT_RELATIVE_LIGHT} and
 * {@link #RIGHT_RELATIVE_LIGHT} first (they are the measured ratio to the view's own lighting). This is only done here: the
 * view itself is the one every other block and facade is drawn with.
 *
 * <p>One instance belongs to one library: it reads the file from it on first use (once, however many threads ask at
 * the same time) and reads it again if it is ever asked by another library, so a replaced pack is never answered from
 * the recipes of the old one.
 */
public final class InventoryRecipes implements TextureLibrary.Synthesizer {

    /** Where a pack keeps its recipes. */
    public static final String ENTRY = "assets/discordsync/recipes/inventory.tsv";

    /** The names this draws: those of a captured inventory picture. */
    static final String PREFIX = "discordsync:inventory/";
    /** The size of the pictures, that of the captured ones. */
    static final int SIZE = 64;

    /**
     * How much lighter than {@link IsometricCube}'s own 100 % the top face of a GregTech inventory picture is; the
     * factor of the <em>tints</em> of the top face's layers (a layer without a tint is white and stays as it is). See
     * {@link #LEFT_RELATIVE_LIGHT} and {@link #RIGHT_RELATIVE_LIGHT} for the sides.
     *
     * <p>GregTech's inventory pictures are lit differently from the view every other block is drawn with, and the
     * captures that recipes replace show it. These three factors are the lighting of the captures measured relative to
     * the view's (100 % top, 80 % left, 60 % right), so that a recipe drawn with the view and these factors looks like
     * its capture. The model: a layer's colour in the capture is {@code texture x min(1, tint x light)} per colour
     * channel, {@code light} depending on the face and the tint white for a layer without one (a lit vertex colour,
     * clamped by the graphics hardware). Drawn here as {@code texture x tint x (the view's 1.0, 0.8 or 0.6)}, what makes
     * the two equal is the factor {@code light / (the view's lighting)}: on the top it multiplies each tint, with the
     * clamp (it brightens, which only shows for a tint: an untinted layer is white times 1.32, clamped, white); on the
     * sides it multiplies the finished face (it only darkens, so nothing clamps and scaling the face is scaling each of
     * its layers).
     *
     * <p><b>How they were fitted.</b> All recipes of the capture were drawn with the three factors 1 and every pixel
     * that the capture and the drawing both draw opaque was compared, face by face (which face a pixel belongs to was
     * taken from drawing the same recipes with white textures). 2,299 cube recipes (553 machine classes: machines,
     * hatches, hulls, multiblock parts, frames, fluid pipes) and 1,102 box recipes (cables and pipes: 5 classes).
     * <ul>
     * <li>Left and right: the factor with the least mean absolute colour error over all pixels of the face (searched in
     * steps of 0.0025) is 0.795 and 0.7275 for the cubes, the same for the 2,034 cubes without any tint, and 0.7975 and
     * 0.730 for the boxes. The median of the captured/drawn ratio per machine is 0.7956 and 0.7260 (10th to 90th
     * percentile 0.7925 to 0.7973 and 0.7241 to 0.7273), and in each of the 14 largest families of machines it lies
     * between 0.792 and 0.808 and between 0.7225 and 0.7278. 0.796 and 0.727 stay within 0.08 of the least error of
     * both kinds.</li>
     * <li>Top: a layer without a tint is exact (the ratio is 1.000, at every percentile, for the 2,034 cubes without a
     * tinted top layer, 2,027 of which have enough bright opaque pixels on the top to measure, and for the 77 boxes).
     * For the 1,290 recipes with a tinted layer on the top (frames, fluid pipes, item pipes, cables) the factor on the
     * tints with the least error is 1.32 in every family (frames, fluid pipes, cables, item pipes, GT++ pipes and
     * cables) and for the median machine (25th to 90th percentile of machines: 1.31 to 1.32); the error of the top
     * face of the 1,240 of them that are one single tinted layer (262 cubes, 978 boxes) fell from 20.0 to 5.0 (cubes)
     * and from 19.7 to 1.25 (boxes). Without the clamp no factor fits that well (the error stays 2 to 5 times as
     * large).</li>
     * </ul>
     *
     * <p><b>What is left</b>, drawn with the factors, over all 3,401 recipes: the mean absolute colour error of a
     * picture (0..255) has a median of 3.4, a 90th percentile of 6.3 and a maximum of 14.9 (22.2 / 26.7 / 34.0 for the
     * cubes before). It is bigger where a texture is animated (the capture shows whichever frame it caught, this the
     * first) or glows (GregTech draws glow layers without lighting): median 2.9 for the 2,377 recipes with neither, 4.2
     * for animated ones, 4.5 for glowing ones and 4.8 for both. See scripts/recipe-render-report.py to measure it.
     */
    public static final double TOP_RELATIVE_LIGHT = 1.32;
    /** The left face relative to the view's 80 %: the whole face is multiplied by this (see {@link #TOP_RELATIVE_LIGHT}). */
    public static final double LEFT_RELATIVE_LIGHT = 0.796;
    /** The right face relative to the view's 60 %: the whole face is multiplied by this (see {@link #TOP_RELATIVE_LIGHT}). */
    public static final double RIGHT_RELATIVE_LIGHT = 0.727;

    /**
     * The largest recipes file that is read: 4 MiB (the real one, for all of GregTech's machines and pipes, is 0.4 MB).
     * A bigger file, or one that inflates to more than it says it will, is not read any further and no recipe is used.
     */
    public static final int MAX_ENTRY_BYTES = 4 * 1024 * 1024;
    /** The most recipes that are kept; the lines after that many are ignored. */
    public static final int MAX_RECIPES = 100_000;

    private static final int MAX_LINE_LENGTH = 8192;
    private static final int MAX_LAYERS_PER_FACE = 8;
    private static final int MAX_REPORTED = 20;
    private static final Pattern NBT_KEY = Pattern.compile("[A-Za-z0-9_-]*");
    private static final Pattern REGISTRY = Pattern.compile("[^\\s]+");
    private static final Pattern TEXTURE_NAME = Pattern.compile("([A-Za-z0-9_.-]+:)?[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*");
    private static final Pattern TINT = Pattern.compile("[0-9A-Fa-f]{6}");
    /** {@code <meta>} or {@code <meta>-<nbt key>} of a captured picture's name. */
    private static final Pattern NAME_TAIL = Pattern.compile("(-?[0-9]{1,10})(?:-([A-Za-z0-9_-]+))?");

    /** One line of the file: what to draw. */
    static final class Recipe {
        enum Kind { CUBE, SPRITE, BOX }

        final Kind kind;
        /** Of a cube: 1 for a full block. */
        final double height;
        /** Of a box: {@code x0, y0, z0, x1, y1, z1} in the model's block space. */
        final double[] box;
        /** Top, left and right of a cube or box (each a list of layers, bottom first); the one list of a sprite. */
        final List<List<IconSpec.Layer>> faces;

        Recipe(Kind kind, double height, double[] box, List<List<IconSpec.Layer>> faces) {
            this.kind = kind;
            this.height = height;
            this.box = box;
            this.faces = Collections.unmodifiableList(faces);
        }
    }

    /** The parsed recipes of one library's pack. */
    static final class Table {
        static final Table EMPTY = new Table(Collections.<String, Recipe>emptyMap(), 0);

        private final Map<String, Recipe> recipes;
        private final int skipped;

        private Table(Map<String, Recipe> recipes, int skipped) {
            this.recipes = recipes;
            this.skipped = skipped;
        }

        int size() {
            return recipes.size();
        }

        /** How many lines were left out because they were not valid. */
        int skipped() {
            return skipped;
        }

        Recipe find(String registry, int meta, String nbtKey) {
            return recipes.get(key(registry, meta, nbtKey));
        }
    }

    private static final class Loaded {
        final TextureLibrary library;
        final Table table;

        Loaded(TextureLibrary library, Table table) {
            this.library = library;
            this.table = table;
        }
    }

    private final PlatformLogger logger;
    private final double topLight;
    private final double leftLight;
    private final double rightLight;
    private final Object loading = new Object();
    private volatile Loaded loaded;

    public InventoryRecipes() {
        this(PlatformLogger.NOOP);
    }

    /** @param logger where the lines of the file that were not understood are reported (as warnings) */
    public InventoryRecipes(PlatformLogger logger) {
        this(logger, TOP_RELATIVE_LIGHT, LEFT_RELATIVE_LIGHT, RIGHT_RELATIVE_LIGHT);
    }

    /**
     * With other lighting than GregTech's (see {@link #TOP_RELATIVE_LIGHT}): the factors of the three faces, {@code 1, 1, 1} for the
     * plain view of the recipes. For tests and for measuring.
     */
    public InventoryRecipes(PlatformLogger logger, double topLight, double leftLight, double rightLight) {
        for (double light : new double[] {topLight, leftLight, rightLight}) {
            if (!(light > 0) || Double.isInfinite(light)) {
                throw new IllegalArgumentException("A light must be a positive number: " + light);
            }
        }
        this.logger = logger;
        this.topLight = topLight;
        this.leftLight = leftLight;
        this.rightLight = rightLight;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public Optional<Texture> synthesize(String location, TextureLibrary library) {
        if (!location.startsWith(PREFIX)) {
            return Optional.empty();
        }
        String rest = location.substring(PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || rest.indexOf('/', slash + 1) >= 0) {
            return Optional.empty();
        }
        Matcher tail = NAME_TAIL.matcher(rest.substring(slash + 1));
        if (!tail.matches()) {
            return Optional.empty();
        }
        String registry;
        int meta;
        try {
            registry = new String(Base64.getUrlDecoder().decode(rest.substring(0, slash)), StandardCharsets.UTF_8);
            meta = Integer.parseInt(tail.group(1));
        } catch (IllegalArgumentException e) { // not base64, or a number that does not fit
            return Optional.empty();
        }
        Recipe recipe = table(library).find(registry, meta, tail.group(2) == null ? "" : tail.group(2));
        return recipe == null ? Optional.<Texture>empty() : draw(recipe, library);
    }

    private Optional<Texture> draw(Recipe recipe, TextureLibrary library) {
        boolean block = recipe.kind != Recipe.Kind.SPRITE;
        List<Texture> faces = new ArrayList<Texture>(recipe.faces.size());
        for (int i = 0; i < recipe.faces.size(); i++) {
            List<IconSpec.Layer> face = recipe.faces.get(i);
            List<IconSpec.Layer> lit = block && i == 0 ? brightened(face, topLight) : face;
            Optional<Texture> composed = ClassicItemRenderer.composeFaceOnBase(lit, library);
            if (!composed.isPresent()) {
                return Optional.empty();
            }
            Texture texture = composed.get();
            if (block && i == 1) {
                texture = lit(texture, leftLight);
            } else if (block && i == 2) {
                texture = lit(texture, rightLight);
            }
            faces.add(texture);
        }
        if (!block) {
            return Optional.of(faces.get(0));
        }
        Canvas canvas = new Canvas(SIZE, SIZE);
        Texture top = turned(faces.get(0));
        Texture left = faces.get(1);
        Texture right = faces.get(2);
        if (recipe.kind == Recipe.Kind.CUBE) {
            IsometricCube.draw(canvas, SIZE, top, left, right, recipe.height);
        } else {
            // The model is turned a quarter turn (see the class comment): its point (x, z) is (z, 1 - x) in the view.
            double[] b = recipe.box;
            BoxModelRenderer.Part part = new BoxModelRenderer.Part(b[2], b[1], 1.0 - b[3], b[5], b[4], 1.0 - b[0])
                .texture(BoxModelRenderer.UP, top)
                .texture(BoxModelRenderer.SOUTH, left)
                .texture(BoxModelRenderer.EAST, right);
            BoxModelRenderer.draw(canvas, SIZE, Collections.singletonList(part));
        }
        return picture(canvas);
    }

    /**
     * The face with each tint of its layers multiplied by {@code light}, each colour channel at most 255; a layer without
     * a tint is white and stays as it is (white times a light of 1 or more is still white). The same list when nothing
     * changes.
     */
    static List<IconSpec.Layer> brightened(List<IconSpec.Layer> face, double light) {
        List<IconSpec.Layer> result = null;
        for (int i = 0; i < face.size(); i++) {
            IconSpec.Layer layer = face.get(i);
            int tint = layer.tint();
            if (tint < 0) {
                continue;
            }
            int scaled = scale(tint >> 16 & 0xFF, light) << 16 | scale(tint >> 8 & 0xFF, light) << 8
                | scale(tint & 0xFF, light);
            if (scaled == (tint & 0xFFFFFF)) {
                continue;
            }
            if (result == null) {
                result = new ArrayList<IconSpec.Layer>(face);
            }
            result.set(i, IconSpec.Layer.tinted(scaled, layer.candidates().toArray(new String[0])));
        }
        return result == null ? face : result;
    }

    /** The texture with every colour multiplied by {@code factor}, at most 255; the alpha stays. */
    static Texture lit(Texture texture, double factor) {
        if (factor == 1.0) {
            return texture;
        }
        int[] pixels = new int[texture.width() * texture.height()];
        for (int y = 0; y < texture.height(); y++) {
            for (int x = 0; x < texture.width(); x++) {
                int argb = texture.pixel(x, y);
                pixels[y * texture.width() + x] = argb & 0xFF000000 | scale(argb >> 16 & 0xFF, factor) << 16
                    | scale(argb >> 8 & 0xFF, factor) << 8 | scale(argb & 0xFF, factor);
            }
        }
        return new Texture(texture.width(), texture.height(), pixels);
    }

    private static int scale(int channel, double factor) {
        return Math.min(255, (int) Math.round(channel * factor));
    }

    /** The canvas as a texture, or empty when nothing at all was drawn (a missing picture, not an invisible one). */
    private static Optional<Texture> picture(Canvas canvas) {
        int[] pixels = new int[canvas.width() * canvas.height()];
        boolean visible = false;
        for (int y = 0; y < canvas.height(); y++) {
            for (int x = 0; x < canvas.width(); x++) {
                int argb = canvas.pixel(x, y);
                pixels[y * canvas.width() + x] = argb;
                visible |= argb >>> 24 != 0;
            }
        }
        return visible ? Optional.of(new Texture(canvas.width(), canvas.height(), pixels)) : Optional.<Texture>empty();
    }

    /**
     * The texture turned so that {@link IsometricCube} (and {@link BoxModelRenderer}), which sample the top with texel
     * {@code (0, 0)} at the back corner, put it at the left corner and {@code (1, 0)} at the back one: the picture
     * sampled at {@code (u, v)} is the original at {@code (1 - v, u)}.
     */
    static Texture turned(Texture texture) {
        int w = texture.width();
        int h = texture.height();
        int[] pixels = new int[w * h];
        for (int y = 0; y < w; y++) { // the result is h wide and w tall
            for (int x = 0; x < h; x++) {
                pixels[y * h + x] = texture.pixel(w - 1 - y, x);
            }
        }
        return new Texture(h, w, pixels);
    }

    // ------------------------------------------------------------------ loading

    private Table table(TextureLibrary library) {
        Loaded current = loaded;
        if (current == null || current.library != library) {
            synchronized (loading) {
                current = loaded;
                if (current == null || current.library != library) {
                    current = new Loaded(library, load(library));
                    loaded = current;
                }
            }
        }
        return current.table;
    }

    /** Never throws and never returns null: a file that cannot be used is no recipes, and (the caller keeps it) not asked again. */
    private Table load(TextureLibrary library) {
        try {
            Optional<byte[]> file = library.file(ENTRY, MAX_ENTRY_BYTES);
            if (!file.isPresent()) {
                return Table.EMPTY;
            }
            if (file.get().length > MAX_ENTRY_BYTES) {
                logger.warn("Inventory icon recipes: " + ENTRY + " is larger than " + MAX_ENTRY_BYTES / (1024 * 1024)
                    + " MiB; no recipe is used.");
                return Table.EMPTY;
            }
            Table table;
            try {
                table = parse(new String(file.get(), StandardCharsets.UTF_8), logger);
            } catch (OutOfMemoryError e) {
                // The one Error caught here, and only around the parsing: the file is the one input of this class that
                // someone else decides the size of, and running out of memory on it should mean "no recipes", not a
                // render that never finishes. What the parse had built is garbage as soon as this returns.
                logger.warn("Inventory icon recipes: ran out of memory reading " + ENTRY + "; no recipe is used.");
                return Table.EMPTY;
            }
            logger.debug("Inventory icon recipes: " + table.size() + " loaded"
                + (table.skipped() == 0 ? "" : ", " + table.skipped() + " lines skipped"));
            return table;
        } catch (RuntimeException e) {
            logger.warn("Inventory icon recipes: " + ENTRY + " could not be read (" + e + "); no recipe is used.");
            return Table.EMPTY;
        }
    }

    /**
     * Reads a recipes file. Every line that is not a comment is either a recipe or is reported with its number and
     * skipped; the first {@value #MAX_REPORTED} such lines are reported, the rest only counted. At most
     * {@value #MAX_RECIPES} recipes are kept: the lines after that are not read.
     */
    static Table parse(String text, PlatformLogger logger) {
        Map<String, Recipe> recipes = new HashMap<String, Recipe>();
        Map<String, IconSpec.Layer> layers = new HashMap<String, IconSpec.Layer>();
        int skipped = 0;
        int number = 0;
        int start = text.startsWith("\uFEFF") ? 1 : 0;
        while (start <= text.length()) {
            int end = text.indexOf('\n', start);
            String line = text.substring(start, end < 0 ? text.length() : end);
            start = end < 0 ? text.length() + 1 : end + 1;
            number++;
            line = stripEnd(line);
            if (line.isEmpty() || line.trim().startsWith("#")) {
                continue;
            }
            if (recipes.size() >= MAX_RECIPES) {
                logger.warn("Inventory icon recipes: more than " + MAX_RECIPES + " recipes; the file is ignored from line "
                    + number + " on.");
                break;
            }
            try {
                parseLine(line, recipes, layers);
            } catch (IllegalArgumentException e) {
                skipped++;
                if (skipped <= MAX_REPORTED) {
                    logger.warn("Inventory icon recipes, line " + number + ": " + e.getMessage() + "; skipped.");
                }
            }
        }
        if (skipped > MAX_REPORTED) {
            logger.warn("Inventory icon recipes: " + (skipped - MAX_REPORTED) + " more lines were skipped.");
        }
        return new Table(Collections.unmodifiableMap(recipes), skipped);
    }

    private static String stripEnd(String line) {
        int end = line.length();
        while (end > 0 && Character.isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end);
    }

    private static void parseLine(String line, Map<String, Recipe> recipes, Map<String, IconSpec.Layer> layers) {
        if (line.length() > MAX_LINE_LENGTH) {
            throw new IllegalArgumentException("the line is longer than " + MAX_LINE_LENGTH + " characters");
        }
        String[] columns = line.split("\t", -1);
        if (columns.length != 4) {
            throw new IllegalArgumentException("expected 4 tab separated columns (registry, meta, nbtKey, spec) but found "
                + columns.length);
        }
        String registry = columns[0].trim();
        if (!REGISTRY.matcher(registry).matches()) {
            throw new IllegalArgumentException("the registry name \"" + registry + "\" is not valid");
        }
        int meta;
        try {
            meta = Integer.parseInt(columns[1].trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("the meta value \"" + columns[1].trim() + "\" is not an integer");
        }
        String nbtKey = columns[2].trim();
        if (!NBT_KEY.matcher(nbtKey).matches()) {
            throw new IllegalArgumentException("the nbt key \"" + nbtKey + "\" has characters other than letters, "
                + "digits, _ and -");
        }
        Recipe recipe = parseSpec(columns[3].trim(), layers);
        String key = key(registry, meta, nbtKey);
        if (recipes.containsKey(key)) {
            throw new IllegalArgumentException("there is a recipe for " + registry + " meta " + meta
                + (nbtKey.isEmpty() ? "" : " nbt " + nbtKey) + " already");
        }
        recipes.put(key, recipe);
    }

    private static String key(String registry, int meta, String nbtKey) {
        return registry + '\t' + meta + '\t' + nbtKey;
    }

    /** @throws IllegalArgumentException with what is wrong when the text is not a spec */
    static Recipe parseSpec(String spec, Map<String, IconSpec.Layer> layers) {
        String[] parts = spec.split(";", -1);
        String kind = parts[0].trim();
        if (kind.equals("cube")) {
            expectParts(parts, 5, "cube;<height>;<top>;<left>;<right>");
            double height = number(parts[1].trim(), "the cube height");
            if (!(height > 0.0 && height <= 1.0)) {
                throw new IllegalArgumentException("the cube height " + parts[1].trim() + " is not in (0, 1]");
            }
            return new Recipe(Recipe.Kind.CUBE, height, null, faces(parts, 2, layers));
        }
        if (kind.equals("sprite")) {
            expectParts(parts, 2, "sprite;<layers>");
            return new Recipe(Recipe.Kind.SPRITE, 1.0, null, faces(parts, 1, layers));
        }
        if (kind.equals("box")) {
            expectParts(parts, 5, "box;<x0>,<y0>,<z0>,<x1>,<y1>,<z1>;<top>;<left>;<right>");
            String[] corners = parts[1].split(",", -1);
            if (corners.length != 6) {
                throw new IllegalArgumentException("a box needs 6 comma separated numbers x0,y0,z0,x1,y1,z1");
            }
            double[] c = new double[6];
            for (int i = 0; i < 6; i++) {
                c[i] = number(corners[i].trim(), "a box corner");
                if (Math.abs(c[i]) > 4.0) {
                    throw new IllegalArgumentException("the box corner " + corners[i].trim() + " is outside -4..4");
                }
            }
            return new Recipe(Recipe.Kind.BOX, 1.0, c, faces(parts, 2, layers));
        }
        throw new IllegalArgumentException("the spec must start with cube;, sprite; or box; but starts with \""
            + (kind.length() > 12 ? kind.substring(0, 12) + "..." : kind) + "\"");
    }

    /** The faces in {@code parts} from {@code first} on. */
    private static List<List<IconSpec.Layer>> faces(String[] parts, int first, Map<String, IconSpec.Layer> layers) {
        List<List<IconSpec.Layer>> faces = new ArrayList<List<IconSpec.Layer>>();
        for (int i = first; i < parts.length; i++) {
            faces.add(face(parts[i], layers));
        }
        return faces;
    }

    private static void expectParts(String[] parts, int count, String form) {
        if (parts.length != count) {
            throw new IllegalArgumentException("a " + parts[0].trim() + " spec is " + form + " but has " + parts.length
                + " parts");
        }
    }

    private static double number(String text, String what) {
        try {
            double value = Double.parseDouble(text);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(what + " \"" + text + "\" is not a number");
        }
    }

    private static List<IconSpec.Layer> face(String text, Map<String, IconSpec.Layer> layers) {
        String[] tokens = text.split(",", -1);
        if (tokens.length > MAX_LAYERS_PER_FACE) {
            throw new IllegalArgumentException("a face has " + tokens.length + " layers, at most " + MAX_LAYERS_PER_FACE
                + " are allowed");
        }
        List<IconSpec.Layer> face = new ArrayList<IconSpec.Layer>(tokens.length);
        for (String token : tokens) {
            face.add(layer(token.trim(), layers));
        }
        return Collections.unmodifiableList(face);
    }

    private static IconSpec.Layer layer(String token, Map<String, IconSpec.Layer> layers) {
        IconSpec.Layer known = layers.get(token);
        if (known != null) {
            return known;
        }
        String names = token;
        int tint = -1;
        int hash = token.indexOf('#');
        if (hash >= 0) {
            names = token.substring(0, hash);
            String color = token.substring(hash + 1);
            if (!TINT.matcher(color).matches()) {
                throw new IllegalArgumentException("the tint \"#" + color + "\" of layer \"" + token + "\" is not #RRGGBB");
            }
            tint = Integer.parseInt(color, 16);
        }
        if (names.isEmpty()) {
            throw new IllegalArgumentException("a layer has no texture name");
        }
        String[] candidates = names.split("\\|", -1);
        for (int i = 0; i < candidates.length; i++) {
            candidates[i] = textureName(candidates[i]);
        }
        IconSpec.Layer layer = tint < 0 ? IconSpec.Layer.of(candidates) : IconSpec.Layer.tinted(tint, candidates);
        layers.put(token, layer);
        return layer;
    }

    private static String textureName(String name) {
        if (!TEXTURE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("\"" + name + "\" is not a texture name (domain:path, made of letters, "
                + "digits and _ . : / -)");
        }
        for (String segment : name.substring(name.indexOf(':') + 1).split("/")) {
            if (segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("\"" + name + "\" is not a texture name (. and .. are not allowed)");
            }
        }
        // A recipe may only name real textures; one that named a captured picture could send the library in circles.
        if (name.toLowerCase(Locale.ROOT).startsWith(PREFIX)) {
            throw new IllegalArgumentException("\"" + name + "\" names a captured inventory picture, not a texture");
        }
        return name;
    }
}
