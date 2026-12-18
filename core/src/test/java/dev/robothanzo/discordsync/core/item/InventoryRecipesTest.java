package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.Canvas;
import dev.robothanzo.discordsync.core.render.IsometricCube;
import dev.robothanzo.discordsync.core.render.Texture;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.within;

/**
 * The run time icon recipes: the file format, and that a {@link TextureLibrary} with {@link InventoryRecipes} draws the
 * same picture from a recipe as the renderer draws from the spec the recipe describes.
 */
class InventoryRecipesTest {

    private static final String MACHINES = "gregtech:gt.blockmachines";
    private static final ItemRenderOptions SCALE_4 = new ItemRenderOptions(true, false, false, true, 4, 1);

    private MemoryAssets assets;
    private final ClassicItemRenderer renderer = new ClassicItemRenderer();

    @BeforeEach
    void setUp() {
        assets = new MemoryAssets().font()
            .pixels("test:blocks/casing_top", 16, 16, pattern(1))
            .pixels("test:blocks/casing_top_turned", 16, 16, counterClockwise(pattern(1)))
            .pixels("test:blocks/corners", 16, 16, corners())
            .pixels("test:blocks/casing_side", 16, 16, pattern(2))
            .pixels("test:blocks/overlay", 16, 16, overlay())
            .pixels("test:blocks/glyph", 16, 16, glyph())
            .pixels("test:blocks/strip", 16, 48, strip())
            .pixels("test:blocks/strip_turned", 16, 16, counterClockwise(pattern(5)))
            .pixels("test:items/gadget", 16, 16, pattern(3))
            .pixels("test:blocks/wire", 16, 16, pattern(4))
            .pixels("test:blocks/wire_turned", 16, 16, counterClockwise(pattern(4)));
    }

    /** Every texel different, so that any mix-up of faces, layers or tints changes the picture. */
    private static int[] pattern(int seed) {
        int[] pixels = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pixels[y * 16 + x] = 0xFF000000 | ((x * 15 + seed * 40) & 0xFF) << 16 | ((y * 15 + seed * 7) & 0xFF) << 8
                    | ((x * y + seed * 29) & 0xFF);
            }
        }
        return pixels;
    }

    /**
     * The picture turned a quarter turn counter-clockwise, written out on its own so as not to repeat the code under
     * test: the top row becomes the left column read from the bottom up, texel (0, 0) goes to the bottom left.
     */
    private static int[] counterClockwise(int[] pixels) {
        int[] turned = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                turned[y * 16 + x] = pixels[x * 16 + (15 - y)];
            }
        }
        return turned;
    }

    /** Gray with a 4x4 red block at the top left, green top right, blue bottom left and yellow bottom right. */
    private static int[] corners() {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, 0xFF808080);
        int[] colors = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00};
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                pixels[y * 16 + x] = colors[0];
                pixels[y * 16 + 12 + x] = colors[1];
                pixels[(12 + y) * 16 + x] = colors[2];
                pixels[(12 + y) * 16 + 12 + x] = colors[3];
            }
        }
        return pixels;
    }

    /** A lit bar across the top four rows with a translucent edge, the rest clear. */
    private static int[] overlay() {
        int[] pixels = new int[16 * 16];
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 16; x++) {
                pixels[y * 16 + x] = y == 3 ? 0x80B0B0B0 : 0xFFB0B0B0;
            }
        }
        return pixels;
    }

    private static int[] glyph() {
        int[] pixels = new int[16 * 16];
        for (int y = 5; y < 11; y++) {
            for (int x = 5; x < 11; x++) {
                pixels[y * 16 + x] = 0xFFFFFF00;
            }
        }
        return pixels;
    }

    /** An animation: three frames, the first one pattern 5, the others solid. */
    private static int[] strip() {
        int[] pixels = new int[16 * 48];
        System.arraycopy(pattern(5), 0, pixels, 0, 16 * 16);
        Arrays.fill(pixels, 16 * 16, 16 * 32, 0xFF00FF00);
        Arrays.fill(pixels, 16 * 32, 16 * 48, 0xFF0000FF);
        return pixels;
    }

    private static String name(String registry, int meta, String nbtKey) {
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(registry.getBytes(StandardCharsets.UTF_8));
        return "discordsync:inventory/" + id + "/" + meta + (nbtKey.isEmpty() ? "" : "-" + nbtKey);
    }

    private static String machine(int meta) {
        return name(MACHINES, meta, "");
    }

    private static String line(String registry, int meta, String nbtKey, String spec) {
        return registry + "\t" + meta + "\t" + nbtKey + "\t" + spec;
    }

    /** Draws the recipes with the plain view (no lighting of GregTech's), which is what most tests compare with. */
    private TextureLibrary library(String... recipeLines) {
        return library(assets, PlatformLogger.NOOP, recipeLines);
    }

    private static TextureLibrary library(MemoryAssets pack, PlatformLogger logger, String... recipeLines) {
        return library(pack, new InventoryRecipes(logger, 1, 1, 1), recipeLines);
    }

    /** Draws the recipes with GregTech's lighting, as the real pack does. */
    private TextureLibrary litLibrary(String... recipeLines) {
        return library(assets, new InventoryRecipes(PlatformLogger.NOOP), recipeLines);
    }

    private static TextureLibrary library(MemoryAssets pack, InventoryRecipes recipes, String... recipeLines) {
        if (recipeLines.length > 0) {
            pack.add(InventoryRecipes.ENTRY, (String.join("\n", recipeLines) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return new TextureLibrary(pack, recipes);
    }

    private static ItemSnapshot item(IconSpec icon) {
        return ItemSnapshot.builder("test:thing", "Thing").tooltipLine("Thing").icon(icon).build();
    }

    private ImageCodec.Pixels icon(IconSpec spec, TextureLibrary library, ItemRenderOptions options) throws IOException {
        List<RenderedImage> images = renderer.render(item(spec), library, options);
        assertThat(images).extracting(RenderedImage::fileName).containsExactly("item.png");
        return ImageCodec.decode(images.get(0).png(), 0, 100_000_000);
    }

    /** An item that has no icon of its own and only the captured picture of this name. */
    private static IconSpec captured(String name) {
        return IconSpec.none().withFallback(IconSpec.Layer.of(name)).preferringFallback();
    }

    private static List<IconSpec.Layer> faceOf(IconSpec.Layer... layers) {
        return Arrays.asList(layers);
    }

    private static IconSpec.Layer layer(String name) {
        return IconSpec.Layer.of(name);
    }

    // ------------------------------------------------------------------ the file

    @Test
    void readsCubeSpriteAndBoxLines() {
        String text = String.join("\n",
            line(MACHINES, 11, "", "cube;1.0;test:blocks/casing_top;test:blocks/casing_side,test:blocks/overlay#79C05A;"
                + "test:blocks/casing_side"),
            line("test:slab", 3, "", "cube;0.5;a:blocks/t;a:blocks/l;a:blocks/r"),
            line("test:item", 0, "", "sprite;a:items/base,a:items/over#00ff80"),
            line("test:wire", 7, "", "box;0.0,0.4375,0.4375,1.0,0.5625,0.5625;a:blocks/w;a:blocks/w;a:blocks/w"),
            line("test:tagged", 2, "0123abcdEF-_", "cube;1;a:blocks/t;a:blocks/l;a:blocks/r"));

        InventoryRecipes.Table table = InventoryRecipes.parse(text, PlatformLogger.NOOP);

        assertThat(table.size()).isEqualTo(5);
        assertThat(table.skipped()).isZero();
        InventoryRecipes.Recipe cube = table.find(MACHINES, 11, "");
        assertThat(cube.kind).isEqualTo(InventoryRecipes.Recipe.Kind.CUBE);
        assertThat(cube.height).isEqualTo(1.0);
        assertThat(cube.faces).hasSize(3);
        assertThat(cube.faces.get(0)).extracting(IconSpec.Layer::texture).containsExactly("test:blocks/casing_top");
        assertThat(cube.faces.get(1)).extracting(IconSpec.Layer::texture)
            .containsExactly("test:blocks/casing_side", "test:blocks/overlay");
        assertThat(cube.faces.get(1)).extracting(IconSpec.Layer::tint).containsExactly(-1, 0x79C05A);
        assertThat(table.find("test:slab", 3, "").height).isEqualTo(0.5);
        InventoryRecipes.Recipe sprite = table.find("test:item", 0, "");
        assertThat(sprite.kind).isEqualTo(InventoryRecipes.Recipe.Kind.SPRITE);
        assertThat(sprite.faces).hasSize(1);
        assertThat(sprite.faces.get(0)).extracting(IconSpec.Layer::tint).containsExactly(-1, 0x00FF80);
        InventoryRecipes.Recipe box = table.find("test:wire", 7, "");
        assertThat(box.kind).isEqualTo(InventoryRecipes.Recipe.Kind.BOX);
        assertThat(box.faces).hasSize(3);
        assertThat(box.box).containsExactly(0.0, 0.4375, 0.4375, 1.0, 0.5625, 0.5625);
        assertThat(table.find("test:tagged", 2, "0123abcdEF-_")).isNotNull();
        assertThat(table.find("test:tagged", 2, "")).as("the nbt key is part of the key").isNull();
        assertThat(table.find(MACHINES, 12, "")).isNull();
    }

    @Test
    void alternativeNamesBelongToOneLayerAndTheTintToAllOfThem() {
        InventoryRecipes.Table table = InventoryRecipes.parse(
            line("a:b", 0, "", "sprite;x:blocks/one|y:blocks/two#aBcDeF,z:blocks/three"), PlatformLogger.NOOP);

        List<IconSpec.Layer> layers = table.find("a:b", 0, "").faces.get(0);

        assertThat(layers).hasSize(2);
        assertThat(layers.get(0).candidates()).containsExactly("x:blocks/one", "y:blocks/two");
        assertThat(layers.get(0).tint()).isEqualTo(0xABCDEF);
        assertThat(layers.get(1).candidates()).containsExactly("z:blocks/three");
        assertThat(layers.get(1).tint()).isEqualTo(-1);
    }

    @Test
    void commentsBlankLinesByteOrderMarkCarriageReturnsAndTrailingWhitespaceAreFine() {
        String text = "\uFEFF# a comment\r\n"
            + "   # an indented comment\r\n"
            + "\r\n"
            + line("a:b", 1, "", "sprite;x:items/one") + "  \t \r\n"
            + "\t\n" // a line of whitespace
            + line("a:b", 2, "", "sprite;x:items/two") + "\r\n"
            + line("a:b", 3, "", "sprite;x:items/three"); // no newline at the end

        InventoryRecipes.Table table = InventoryRecipes.parse(text, PlatformLogger.NOOP);

        assertThat(table.size()).isEqualTo(3);
        assertThat(table.skipped()).isZero();
        assertThat(table.find("a:b", 1, "").faces.get(0).get(0).texture()).isEqualTo("x:items/one");
        assertThat(table.find("a:b", 3, "").faces.get(0).get(0).texture()).isEqualTo("x:items/three");
    }

    /** Each of these lines is wrong in a different way; the good lines around them must still load. */
    private static final String[][] MALFORMED = {
        {"only\tthree\tcolumns", "expected 4"},
        {"a:b\t1\t\tsprite;x:items/a\textra column", "expected 4"},
        {"a:b\tone\t\tsprite;x:items/a", "not an integer"},
        {"a:b\t99999999999\t\tsprite;x:items/a", "not an integer"},
        {"\t1\t\tsprite;x:items/a", "registry"},
        {"a b\t1\t\tsprite;x:items/a", "registry"},
        {"a:b\t1\tbad key!\tsprite;x:items/a", "nbt key"},
        {"a:b\t1\t\tcylinder;x:items/a", "cube;, sprite; or box;"},
        {"a:b\t1\t\t", "expected 4"}, // the trailing tabs are whitespace at the end of the line
        {"a:b\t1\t\tcube;1;x:blocks/t;x:blocks/l", "cube spec"},
        {"a:b\t1\t\tcube;1;x:blocks/t;x:blocks/l;x:blocks/r;x:blocks/extra", "cube spec"},
        {"a:b\t1\t\tcube;tall;x:blocks/t;x:blocks/l;x:blocks/r", "not a number"},
        {"a:b\t1\t\tcube;0;x:blocks/t;x:blocks/l;x:blocks/r", "(0, 1]"},
        {"a:b\t1\t\tcube;1.5;x:blocks/t;x:blocks/l;x:blocks/r", "(0, 1]"},
        {"a:b\t1\t\tcube;NaN;x:blocks/t;x:blocks/l;x:blocks/r", "not a number"},
        {"a:b\t1\t\tsprite;x:items/a;x:items/b", "sprite spec"},
        {"a:b\t1\t\tsprite;x:items/a#12345", "#RRGGBB"},
        {"a:b\t1\t\tsprite;x:items/a#12345G", "#RRGGBB"},
        {"a:b\t1\t\tsprite;x:items/a#1234567", "#RRGGBB"},
        {"a:b\t1\t\tsprite;x:items/a b", "not a texture name"},
        {"a:b\t1\t\tsprite;x:items/a,,x:items/b", "no texture name"},
        {"a:b\t1\t\tsprite;", "no texture name"},
        {"a:b\t1\t\tsprite;x:items/a|", "not a texture name"},
        {"a:b\t1\t\tsprite;x:items/../../etc/passwd", ".. are not allowed"},
        {"a:b\t1\t\tsprite;x:items//a", "not a texture name"},
        {"a:b\t1\t\tsprite;x:items/a/", "not a texture name"},
        {"a:b\t1\t\tsprite;x:a:b", "not a texture name"},
        {"a:b\t1\t\tsprite;discordsync:inventory/YQ/0", "captured inventory picture"},
        {"a:b\t1\t\tsprite;x:items/a,DiscordSync:Inventory/YQ/0", "captured inventory picture"},
        {"a:b\t1\t\tsprite;a,b,c,d,e,f,g,h,i", "at most 8"},
        {"a:b\t1\t\tbox;0,0,0,1,1;x:blocks/t;x:blocks/l;x:blocks/r", "6 comma separated"},
        {"a:b\t1\t\tbox;0,0,0,1,1,x;x:blocks/t;x:blocks/l;x:blocks/r", "not a number"},
        {"a:b\t1\t\tbox;0,0,0,1,1,9;x:blocks/t;x:blocks/l;x:blocks/r", "outside -4..4"},
    };

    @Test
    void aMalformedLineIsSkippedAndReportedOnceWithItsNumberWhileTheRestLoads() {
        List<String> lines = new ArrayList<String>();
        List<Integer> badLines = new ArrayList<Integer>();
        lines.add("# first");
        lines.add(line("ok:one", 1, "", "sprite;x:items/one")); // line 2
        for (String[] bad : MALFORMED) {
            lines.add(bad[0]);
            badLines.add(lines.size());
            lines.add(line("ok:two", lines.size(), "", "sprite;x:items/two")); // a good one after every bad one
        }
        lines.add(line("ok:one", 1, "", "sprite;x:items/again")); // a duplicate of line 2
        badLines.add(lines.size());
        StringBuilder longLine = new StringBuilder(line("ok:long", 1, "", "sprite;x:items/a"));
        while (longLine.length() < 9000) {
            longLine.append(",x:items/a");
        }
        lines.add(longLine.toString());
        badLines.add(lines.size());
        RecordingLogger logger = new RecordingLogger();

        InventoryRecipes.Table table = InventoryRecipes.parse(String.join("\n", lines), logger);

        assertThat(table.size()).as("every good line").isEqualTo(1 + MALFORMED.length);
        assertThat(table.skipped()).isEqualTo(MALFORMED.length + 2);
        assertThat(table.find("ok:one", 1, "").faces.get(0).get(0).texture()).as("the first of two duplicates wins")
            .isEqualTo("x:items/one");
        // only the first 20 are told one by one, then one line for the rest
        assertThat(logger.warnings).hasSize(21);
        for (int i = 0; i < 20; i++) {
            assertThat(logger.warnings.get(i)).startsWith("Inventory icon recipes, line " + badLines.get(i) + ": ")
                .endsWith("skipped.");
        }
        assertThat(logger.warnings.get(20)).contains(String.valueOf(MALFORMED.length + 2 - 20) + " more lines");
    }

    @Test
    void everyKindOfMalformedLineIsExplainedByItsOwnMessage() {
        for (String[] bad : MALFORMED) {
            RecordingLogger logger = new RecordingLogger();

            InventoryRecipes.Table table = InventoryRecipes.parse("# c\n" + bad[0] + "\n", logger);

            assertThat(table.size()).as(bad[0]).isZero();
            assertThat(logger.warnings).as(bad[0]).hasSize(1);
            assertThat(logger.warnings.get(0)).as(bad[0]).startsWith("Inventory icon recipes, line 2: ")
                .contains(bad[1]);
        }
    }

    @Test
    void emptyAndGarbageFilesGiveNoRecipesAndNoException() {
        RecordingLogger logger = new RecordingLogger();

        assertThat(InventoryRecipes.parse("", logger).size()).isZero();
        assertThat(InventoryRecipes.parse("\n\n\n", logger).size()).isZero();
        assertThat(InventoryRecipes.parse("# nothing but comments\n#\n", logger).size()).isZero();
        assertThat(logger.warnings).isEmpty();
        byte[] noise = new byte[3000];
        new java.util.Random(7).nextBytes(noise);
        InventoryRecipes.Table table = InventoryRecipes.parse(new String(noise, StandardCharsets.UTF_8), logger);
        assertThat(table.size()).isZero();
        assertThat(table.skipped()).isPositive();
    }

    // ------------------------------------------------------------------ drawing

    private static final String CUBE_RECIPE = "cube;1.0;test:blocks/casing_top;"
        + "test:blocks/casing_side,test:blocks/overlay#79C05A,test:blocks/glyph;test:blocks/casing_side#FF8000";

    /** The cube a recipe says, with the top that is already turned, so that it is drawn the plain way. */
    private static IconSpec cubeOfTheRecipe() {
        return IconSpec.cube(
            faceOf(layer("test:blocks/casing_top_turned")),
            faceOf(layer("test:blocks/casing_side"), IconSpec.Layer.tinted(0x79C05A, "test:blocks/overlay"),
                layer("test:blocks/glyph")),
            faceOf(IconSpec.Layer.tinted(0xFF8000, "test:blocks/casing_side")), 1.0);
    }

    @Test
    void aRecipeIsDrawnPixelForPixelLikeTheCubeItDescribes() throws Exception {
        TextureLibrary library = library(line(MACHINES, 11, "", CUBE_RECIPE));

        ImageCodec.Pixels fromRecipe = icon(captured(machine(11)), library, SCALE_4);
        ImageCodec.Pixels fromSpec = icon(cubeOfTheRecipe(), library, SCALE_4);

        assertThat(fromRecipe.width()).isEqualTo(64);
        assertThat(fromRecipe.argb()).isEqualTo(fromSpec.argb());
        assertThat(opaque(fromRecipe)).as("something was drawn").isGreaterThan(1000);
    }

    @Test
    void theTextureOfARecipeIsTheCubeDrawnByIsometricCubeAtTheSizeOfACapturedIcon() {
        TextureLibrary library = library(line(MACHINES, 11, "", CUBE_RECIPE));
        Texture top = ClassicItemRenderer.composeFace(cubeOfTheRecipe().faces().get(0), library).get();
        Texture left = ClassicItemRenderer.composeFace(cubeOfTheRecipe().faces().get(1), library).get();
        Texture right = ClassicItemRenderer.composeFace(cubeOfTheRecipe().faces().get(2), library).get();
        Canvas expected = new Canvas(64, 64);
        IsometricCube.draw(expected, 64, top, left, right, 1.0);

        Texture drawn = library.texture(machine(11)).get();

        assertThat(drawn.width()).isEqualTo(64);
        assertThat(drawn.height()).isEqualTo(64);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                assertThat(drawn.pixel(x, y)).as("pixel " + x + "," + y).isEqualTo(expected.pixel(x, y));
            }
        }
    }

    @Test
    void aSlabRecipeIsDrawnLikeTheHalfCube() throws Exception {
        TextureLibrary library = library(line("test:slab", 3, "",
            "cube;0.5;test:blocks/casing_top;test:blocks/casing_side;test:blocks/casing_side"));

        ImageCodec.Pixels fromRecipe = icon(captured(name("test:slab", 3, "")), library, SCALE_4);
        ImageCodec.Pixels fromSpec = icon(IconSpec.cube(faceOf(layer("test:blocks/casing_top_turned")),
            faceOf(layer("test:blocks/casing_side")), faceOf(layer("test:blocks/casing_side")), 0.5), library, SCALE_4);

        assertThat(fromRecipe.argb()).isEqualTo(fromSpec.argb());
    }

    @Test
    void aSpriteRecipeIsDrawnLikeTheSpriteAtAnyIconScale() throws Exception {
        TextureLibrary library = library(line("test:gadget", 0, "", "sprite;test:items/gadget,test:blocks/glyph#40C080"));
        IconSpec sprite = IconSpec.sprite(layer("test:items/gadget"), IconSpec.Layer.tinted(0x40C080, "test:blocks/glyph"));

        for (int scale : new int[] {1, 3, 4, 6}) {
            ItemRenderOptions options = new ItemRenderOptions(true, false, false, true, scale, 1);
            assertThat(icon(captured(name("test:gadget", 0, "")), library, options).argb())
                .as("icon scale " + scale).isEqualTo(icon(sprite, library, options).argb());
        }
    }

    @Test
    void aBoxRecipeIsDrawnLikeTheModelItDescribes() throws Exception {
        TextureLibrary library = library(line("test:wire", 7, "",
            "box;0.0,0.4375,0.4375,1.0,0.5625,0.5625;test:blocks/wire;test:blocks/wire#5050FA;test:blocks/wire"));
        // The model's box x 0..1, y 0.4375..0.5625, z 0.4375..0.5625 is, in the view of an ordinary block, the box that
        // is turned a quarter turn: (x, z) there is (z, 1 - x), so it runs along z, and its top is the turned one.
        IconSpec model = IconSpec.model(IconSpec.Box.of(0.4375, 0.4375, 0.0, 0.5625, 0.5625, 1.0).topLeftRight(
            layer("test:blocks/wire_turned"), IconSpec.Layer.tinted(0x5050FA, "test:blocks/wire"),
            layer("test:blocks/wire")));

        ImageCodec.Pixels fromRecipe = icon(captured(name("test:wire", 7, "")), library, SCALE_4);

        assertThat(fromRecipe.argb()).isEqualTo(icon(model, library, SCALE_4).argb());
        assertThat(opaque(fromRecipe)).isPositive();
    }

    @Test
    void theTopTextureIsTurnedSoThatItsTopLeftTexelIsAtTheLeftCornerOfTheTopFace() throws Exception {
        TextureLibrary library = library(line(MACHINES, 60, "",
            "cube;1.0;test:blocks/corners;test:blocks/casing_side;test:blocks/casing_side"));

        Texture drawn = library.texture(machine(60)).get();

        // texel (0, 0) red at the left corner, (1, 0) green at the back (top) corner, (0, 1) blue at the front corner
        // (the bottom of the rhombus) and (1, 1) yellow at the right corner; the top face is not shaded
        assertThat(drawn.pixel(9, 15)).as("left corner").isEqualTo(0xFFFF0000);
        assertThat(drawn.pixel(32, 5)).as("back corner").isEqualTo(0xFF00FF00);
        assertThat(drawn.pixel(32, 26)).as("front corner").isEqualTo(0xFF0000FF);
        assertThat(drawn.pixel(55, 15)).as("right corner").isEqualTo(0xFFFFFF00);
        assertThat(drawn.pixel(32, 16)).as("and gray in between").isEqualTo(0xFF808080);
    }

    @Test
    void theSidesAreUprightTheLeftFaceBeingTheFirstOfTheTwoAndTheRightFaceTheSecond() throws Exception {
        TextureLibrary library = library(line(MACHINES, 61, "",
            "cube;1.0;test:blocks/casing_top;test:blocks/corners;test:blocks/glyph"));

        Texture drawn = library.texture(machine(61)).get();

        // the left face is lit at 80 %: gray 0x80 becomes 0x66; the markers sit in its four corners, upright
        double hw = 10 * Math.sqrt(0.5) / 16;
        double hd = hw / 2;
        double edge = 10 * Math.sqrt(0.75) / 16;
        double top = 0.5 - (2 * hd + edge) / 2;
        double[] u = {0.125, 0.875, 0.125, 0.875};
        double[] v = {0.125, 0.125, 0.875, 0.875};
        int[] expected = {0xFFCC0000, 0xFF00CC00, 0xFF0000CC, 0xFFCCCC00};
        String[] where = {"upper left", "upper right", "lower left", "lower right"};
        for (int i = 0; i < 4; i++) {
            int x = (int) Math.floor(64 * (0.5 - hw + u[i] * hw));
            int y = (int) Math.floor(64 * (top + hd + u[i] * hd + v[i] * edge));
            assertThat(drawn.pixel(x, y)).as(where[i] + " of the left face").isEqualTo(expected[i]);
        }
        assertThat(drawn.pixel(16, 40)).as("middle of the left face").isEqualTo(0xFF666666);
    }

    @Test
    void aBoxIsTurnedWithTheCubeSoItRunsAlongTheModelsXAxisFromLowerLeftToUpperRight() throws Exception {
        TextureLibrary library = library(line("test:wire", 7, "",
            "box;0.0,0.4375,0.4375,1.0,0.5625,0.5625;test:blocks/wire;test:blocks/wire;test:blocks/wire"));
        Texture drawn = library.texture(name("test:wire", 7, "")).get();
        // GregTech's own projection of a model point: sx = 0.5 + HW (x + z - 1), sy = TOP + HD (1 - x + z) + EDGE (1 - y)
        double hw = 10 * Math.sqrt(0.5) / 16;
        double hd = hw / 2;
        double edge = 10 * Math.sqrt(0.75) / 16;
        double top = 0.5 - (2 * hd + edge) / 2;
        int[] xs = new int[2];
        int[] ys = new int[2];
        double[] along = {0.05, 0.95};
        for (int i = 0; i < 2; i++) {
            xs[i] = (int) Math.floor(64 * (0.5 + hw * (along[i] + 0.5 - 1)));
            ys[i] = (int) Math.floor(64 * (top + hd * (1 - along[i] + 0.5) + edge * (1 - 0.5)));
            assertThat(drawn.pixel(xs[i], ys[i]) >>> 24).as("the bar at x = " + along[i]).isEqualTo(255);
        }
        assertThat(xs[0]).isLessThan(xs[1]);
        assertThat(ys[0]).as("the end at x = 0 is lower than the end at x = 1").isGreaterThan(ys[1]);
        assertThat(drawn.pixel(xs[0], ys[0] - 14) >>> 24).as("and nothing above it").isZero();
    }

    @Test
    void turnedGivesTheOriginalSampledAtOneMinusVAndU() {
        // 3 wide, 2 tall: the result is 2 wide, 3 tall
        Texture original = new Texture(3, 2, new int[] {1, 2, 3, 4, 5, 6});

        Texture turned = InventoryRecipes.turned(original);

        assertThat(turned.width()).isEqualTo(2);
        assertThat(turned.height()).isEqualTo(3);
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 2; x++) {
                double u = (x + 0.5) / 2;
                double v = (y + 0.5) / 3;
                assertThat(turned.pixel(x, y)).as(x + "," + y).isEqualTo(original.sample(1 - v, u));
            }
        }
        assertThat(turned.pixel(0, 0)).as("the top right of the original is at the top left").isEqualTo(3);
    }

    @Test
    void theNbtKeyAddressesItsOwnRecipe() {
        TextureLibrary library = library(
            line("test:tagged", 2, "", "sprite;test:items/gadget"),
            line("test:tagged", 2, "abc123", "sprite;test:blocks/glyph"));

        assertThat(library.texture(name("test:tagged", 2, "abc123")).get().pixel(8, 8)).isEqualTo(0xFFFFFF00);
        assertThat(library.texture(name("test:tagged", 2, "")).get().pixel(8, 8)).isEqualTo(pattern(3)[8 * 16 + 8]);
        assertThat(library.texture(name("test:tagged", 2, "ffff"))).as("no recipe for that key").isEmpty();
        assertThat(library.texture(name("test:tagged", 3, ""))).isEmpty();
    }

    @Test
    void aFileOfThePackWinsOverTheRecipeForTheSameName() throws Exception {
        assets.pixels(machine(11), 64, 64, filled(64 * 64, 0xFF123456));
        TextureLibrary library = library(line(MACHINES, 11, "", CUBE_RECIPE), line(MACHINES, 12, "", CUBE_RECIPE));

        Texture file = library.texture(machine(11)).get();
        Texture recipe = library.texture(machine(12)).get();

        assertThat(file.pixel(32, 32)).isEqualTo(0xFF123456);
        assertThat(file.pixel(0, 0)).isEqualTo(0xFF123456);
        assertThat(recipe.pixel(0, 0)).as("the other one has no file and is drawn").isEqualTo(0);
        assertThat(recipe.pixel(32, 16) >>> 24).isEqualTo(255);
    }

    private static int[] filled(int count, int argb) {
        int[] pixels = new int[count];
        Arrays.fill(pixels, argb);
        return pixels;
    }

    @Test
    void aRecipeWhoseTexturesAreMissingIsAMissingPicture() throws Exception {
        TextureLibrary library = library(
            line(MACHINES, 20, "", "cube;1;test:blocks/nope;test:blocks/casing_side;test:blocks/casing_side"),
            line(MACHINES, 21, "", "cube;1;test:blocks/casing_top;test:blocks/casing_side;test:blocks/nope"),
            line(MACHINES, 22, "", "sprite;test:items/nope"));
        IconSpec base = IconSpec.cube(faceOf(layer("test:blocks/glyph")), faceOf(layer("test:blocks/glyph")),
            faceOf(layer("test:blocks/glyph")), 1.0);

        for (int meta = 20; meta <= 22; meta++) {
            assertThat(library.texture(machine(meta))).as("meta " + meta).isEmpty();
            assertThat(library.has(machine(meta))).isFalse();
            // exactly like a captured sprite that the pack does not have: the item's own layers are drawn instead...
            assertThat(icon(base.withFallback(layer(machine(meta))).preferringFallback(), library, SCALE_4).argb())
                .as("meta " + meta).isEqualTo(icon(base, library, SCALE_4).argb());
            // ...or, with none, no picture at all
            assertThat(renderer.render(item(captured(machine(meta))), library, SCALE_4)).isEmpty();
        }
    }

    @Test
    void anOverlayThatIsMissingIsLeftOutButAFaceWithoutItsBaseDrawsNothing() throws Exception {
        TextureLibrary library = library(
            line(MACHINES, 30, "", "cube;1;test:blocks/casing_top;test:blocks/casing_side,test:blocks/nope;"
                + "test:blocks/casing_side"),
            line(MACHINES, 31, "", "cube;1;test:blocks/casing_top;test:blocks/nope,test:blocks/overlay;"
                + "test:blocks/casing_side"));
        IconSpec plain = IconSpec.cube(faceOf(layer("test:blocks/casing_top_turned")),
            faceOf(layer("test:blocks/casing_side")), faceOf(layer("test:blocks/casing_side")), 1.0);

        assertThat(icon(captured(machine(30)), library, SCALE_4).argb()).isEqualTo(icon(plain, library, SCALE_4).argb());
        assertThat(library.texture(machine(31))).isEmpty();
    }

    @Test
    void theFirstAlternativeThatExistsIsUsed() throws Exception {
        TextureLibrary library = library(line(MACHINES, 40, "",
            "cube;1;test:blocks/nope|test:blocks/casing_top|test:blocks/glyph;test:blocks/casing_side|test:blocks/nope;"
                + "test:blocks/nope|test:blocks/casing_side"));
        IconSpec plain = IconSpec.cube(faceOf(layer("test:blocks/casing_top_turned")),
            faceOf(layer("test:blocks/casing_side")), faceOf(layer("test:blocks/casing_side")), 1.0);

        assertThat(icon(captured(machine(40)), library, SCALE_4).argb()).isEqualTo(icon(plain, library, SCALE_4).argb());
    }

    @Test
    void anAnimatedTextureShowsItsFirstFrame() throws Exception {
        TextureLibrary library = library(line(MACHINES, 50, "",
            "cube;1;test:blocks/strip;test:blocks/strip;test:blocks/strip"));
        IconSpec first = IconSpec.cube(faceOf(layer("test:blocks/strip_turned")), faceOf(layer("test:blocks/strip")),
            faceOf(layer("test:blocks/strip")), 1.0);

        ImageCodec.Pixels fromRecipe = icon(captured(machine(50)), library, SCALE_4);

        assertThat(fromRecipe.argb()).isEqualTo(icon(first, library, SCALE_4).argb());
    }

    @Test
    void aSpriteRecipeOfAnAnimatedTextureIsItsFirstFrameAtItsOwnResolution() {
        TextureLibrary library = library(line("test:anim", 0, "", "sprite;test:blocks/strip"));

        Texture drawn = library.texture(name("test:anim", 0, "")).get();

        assertThat(drawn.width()).isEqualTo(16);
        assertThat(drawn.height()).isEqualTo(16);
        assertThat(drawn.pixel(3, 3)).isEqualTo(pattern(5)[3 * 16 + 3]);
    }

    @Test
    void namesThatAreNotRecipesAreNotAnsweredAndNeverThrow() {
        TextureLibrary library = library(line(MACHINES, 11, "", CUBE_RECIPE));
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(MACHINES.getBytes(StandardCharsets.UTF_8));

        for (String location : new String[] {
            "minecraft:blocks/stone", "test:blocks/casing_top2", "discordsync:inventory/", "discordsync:inventory/" + id,
            "discordsync:inventory/" + id + "/", "discordsync:inventory/" + id + "/abc",
            "discordsync:inventory/" + id + "/11/extra", "discordsync:inventory/!!!!/11",
            "discordsync:inventory/" + id + "/99999999999", "discordsync:inventory//11", "discordsync:inventory/" + id + "/11-",
            "discordsync:inventory/" + id + "/11-bad key"}) {
            assertThat(library.texture(location)).as(location).isEmpty();
        }
        assertThat(library.texture(machine(11))).isPresent();
    }

    @Test
    void aPackWithoutRecipesDrawsNothingAndDoesNotComplain() {
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = new TextureLibrary(assets, new InventoryRecipes(logger));

        assertThat(library.texture(machine(11))).isEmpty();
        assertThat(library.texture(machine(12))).isEmpty();
        assertThat(logger.warnings).isEmpty();
    }

    @Test
    void malformedLinesAreReportedOnceWhenTheFileIsFirstUsedAndTheRestStillDraws() {
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = library(assets, logger,
            "garbage", line(MACHINES, 11, "", CUBE_RECIPE), "more\tgarbage");

        assertThat(library.texture(machine(11))).isPresent();
        assertThat(library.texture(machine(12))).isEmpty();
        assertThat(library.texture(machine(13))).isEmpty();

        assertThat(logger.warnings).hasSize(2);
        assertThat(logger.warnings.get(0)).contains("line 1");
        assertThat(logger.warnings.get(1)).contains("line 3");
    }

    @Test
    void aTextureDrawnForARecipeIsCachedByTheLibrary() {
        TextureLibrary library = library(line(MACHINES, 11, "", CUBE_RECIPE));

        Texture first = library.texture(machine(11)).get();

        assertThat(library.texture(machine(11)).get()).isSameAs(first);
    }

    // ------------------------------------------------------------------ the pack changes, and many threads

    @Test
    void anotherLibraryIsDrawnFromItsOwnRecipesWhetherOrNotTheSynthesizerIsShared() {
        MemoryAssets first = new MemoryAssets().texture("test:items/red", 16, 16, 0xFFFF0000)
            .texture("test:items/green", 16, 16, 0xFF00FF00);
        MemoryAssets second = new MemoryAssets().texture("test:items/red", 16, 16, 0xFFFF0000)
            .texture("test:items/green", 16, 16, 0xFF00FF00);
        first.add(InventoryRecipes.ENTRY, line("a:b", 1, "", "sprite;test:items/red").getBytes(StandardCharsets.UTF_8));
        second.add(InventoryRecipes.ENTRY, line("a:b", 1, "", "sprite;test:items/green").getBytes(StandardCharsets.UTF_8));
        InventoryRecipes shared = new InventoryRecipes();
        TextureLibrary one = new TextureLibrary(first, shared);
        TextureLibrary two = new TextureLibrary(second, shared);

        assertThat(one.texture(name("a:b", 1, "")).get().pixel(0, 0)).isEqualTo(0xFFFF0000);
        assertThat(two.texture(name("a:b", 1, "")).get().pixel(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(one.texture(name("a:b", 1, "")).get().pixel(0, 0)).as("and back again").isEqualTo(0xFFFF0000);
    }

    /** Counts how often the recipes file is read, and is slow at it so that threads really do meet there. */
    private static final class CountingAssets implements AssetSource {
        final MemoryAssets inner;
        final AtomicInteger recipeReads = new AtomicInteger();

        CountingAssets(MemoryAssets inner) {
            this.inner = inner;
        }

        @Override
        public Optional<byte[]> read(String path) {
            if (path.equals(InventoryRecipes.ENTRY)) {
                recipeReads.incrementAndGet();
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return inner.read(path);
        }
    }

    @Test
    void theRecipesAreReadAndParsedOnceWhateverNumberOfThreadsAskAtTheSameTime() throws Exception {
        List<String> lines = new ArrayList<String>();
        for (int meta = 0; meta < 40; meta++) {
            lines.add(line(MACHINES, meta, "", CUBE_RECIPE));
        }
        assets.add(InventoryRecipes.ENTRY, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        CountingAssets counting = new CountingAssets(assets);
        RecordingLogger logger = new RecordingLogger();
        final TextureLibrary library = new TextureLibrary(counting, new InventoryRecipes(logger));
        final int threads = 16;
        final CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<int[]>> results = new ArrayList<Future<int[]>>();
            for (int i = 0; i < threads; i++) {
                final int meta = i % 4; // several threads ask for the very same picture too
                results.add(pool.submit(new Callable<int[]>() {
                    @Override
                    public int[] call() throws Exception {
                        start.await();
                        Texture texture = library.texture(machine(meta)).get();
                        int[] pixels = new int[64 * 64];
                        for (int y = 0; y < 64; y++) {
                            for (int x = 0; x < 64; x++) {
                                pixels[y * 64 + x] = texture.pixel(x, y);
                            }
                        }
                        return pixels;
                    }
                }));
            }
            start.countDown();
            Map<Integer, int[]> byMeta = new HashMap<Integer, int[]>();
            for (int i = 0; i < threads; i++) {
                int[] pixels = results.get(i).get(30, TimeUnit.SECONDS);
                int[] known = byMeta.get(i % 4);
                if (known == null) {
                    byMeta.put(i % 4, pixels);
                } else {
                    assertThat(pixels).isEqualTo(known);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(counting.recipeReads.get()).isEqualTo(1);
        assertThat(logger.warnings).isEmpty();
        assertThat(library.texture(machine(39))).isPresent();
        assertThat(counting.recipeReads.get()).as("and never again").isEqualTo(1);
    }

    private static int opaque(ImageCodec.Pixels pixels) {
        int count = 0;
        for (int argb : pixels.argb()) {
            if (argb >>> 24 != 0) {
                count++;
            }
        }
        return count;
    }

    @Test
    void aRecipeCannotNameAnotherRecipeSoNothingLoopsForever() {
        // such a line is refused when it is read; and a library asked for a name that has no recipe just says no
        InventoryRecipes.Table table = InventoryRecipes.parse(
            line("a:b", 1, "", "sprite;discordsync:inventory/" + "YTpi" + "/2"), PlatformLogger.NOOP);

        assertThat(table.size()).isZero();
        assertThat(table.skipped()).isEqualTo(1);
        assertThat(table.find("a:b", 1, "")).isNull();
    }

    // ------------------------------------------------------------------ the lighting of GregTech's pictures

    private static int channel(int argb, int shift) {
        return argb >> shift & 0xFF;
    }

    private static int count(Texture texture, int redFrom, int redTo, int greenFrom, int greenTo, int blueFrom, int blueTo) {
        int count = 0;
        for (int y = 0; y < texture.height(); y++) {
            for (int x = 0; x < texture.width(); x++) {
                int argb = texture.pixel(x, y);
                if (argb >>> 24 == 255 && channel(argb, 16) >= redFrom && channel(argb, 16) <= redTo
                    && channel(argb, 8) >= greenFrom && channel(argb, 8) <= greenTo
                    && channel(argb, 0) >= blueFrom && channel(argb, 0) <= blueTo) {
                    count++;
                }
            }
        }
        return count;
    }

    private void solidTextures() {
        assets.texture("test:blocks/solid_red", 16, 16, 0xFFC80000)
            .texture("test:blocks/solid_green", 16, 16, 0xFF00C800)
            .texture("test:blocks/solid_blue", 16, 16, 0xFF0000C8)
            .texture("test:blocks/solid_gray", 16, 16, 0xFF808080);
    }

    @Test
    void theMeasuredFactorsAreWhatTheirJavadocSays() {
        assertThat(InventoryRecipes.TOP_RELATIVE_LIGHT).isBetween(1.30, 1.34);
        assertThat(InventoryRecipes.LEFT_RELATIVE_LIGHT).isBetween(0.79, 0.80);
        assertThat(InventoryRecipes.RIGHT_RELATIVE_LIGHT).isBetween(0.72, 0.73);
    }

    @Test
    void theSidesAreScaledByTheirFactorsAndTheTopOfAnUntintedTextureIsNot() {
        solidTextures();
        String recipe = line(MACHINES, 70, "", "cube;1.0;test:blocks/solid_red;test:blocks/solid_green;test:blocks/solid_blue");
        Texture plain = library(recipe).texture(machine(70)).get();
        Texture lit = litLibrary(recipe).texture(machine(70)).get();

        // the view shades the sides 80 and 60 %: 200 becomes 160 and 120, the top stays as it is
        assertThat(plain.pixel(32, 16)).as("plain top").isEqualTo(0xFFC80000);
        assertThat(plain.pixel(16, 40)).as("plain left").isEqualTo(0xFF00A000);
        assertThat(plain.pixel(48, 40)).as("plain right").isEqualTo(0xFF000078);
        // the same, with the left face scaled by 0.796 and the right one by 0.727 first
        assertThat(lit.pixel(32, 16)).as("lit top").isEqualTo(0xFFC80000);
        assertThat(channel(lit.pixel(16, 40), 8)).as("lit left").isCloseTo((int) Math.round(200 * 0.796 * 0.8), within(1));
        assertThat(channel(lit.pixel(48, 40), 0)).as("lit right").isCloseTo((int) Math.round(200 * 0.727 * 0.6), within(1));
        assertThat(lit.pixel(16, 40) >>> 24).as("alpha").isEqualTo(255);
        assertThat(channel(lit.pixel(16, 40), 16) + channel(lit.pixel(16, 40), 0)).as("no other color appears").isZero();
        assertThat(channel(lit.pixel(48, 40), 16) + channel(lit.pixel(48, 40), 8)).isZero();
    }

    @Test
    void aTintOnTheTopIsBrightenedAndStopsAtWhite() {
        solidTextures();
        String blue = line(MACHINES, 71, "", "cube;1.0;test:blocks/solid_gray#5050FA;test:blocks/solid_gray;test:blocks/solid_gray");
        String frame = line(MACHINES, 72, "", "cube;1.0;test:blocks/solid_gray#E1DCFF;test:blocks/solid_gray;test:blocks/solid_gray");

        Texture plain = library(blue, frame).texture(machine(71)).get();
        Texture litBlue = litLibrary(blue, frame).texture(machine(71)).get();
        Texture litFrame = litLibrary(blue, frame).texture(machine(72)).get();

        // gray 128 times the tint: 80/255 plain, 106/255 (80 x 1.32) lit; blue 250 x 1.32 is more than white
        assertThat(channel(plain.pixel(32, 16), 16)).as("plain red").isCloseTo(40, within(1));
        assertThat(channel(litBlue.pixel(32, 16), 16)).as("lit red").isCloseTo(53, within(1));
        assertThat(channel(litBlue.pixel(32, 16), 8)).as("lit green").isCloseTo(53, within(1));
        assertThat(channel(litBlue.pixel(32, 16), 0)).as("lit blue, clamped").isCloseTo(128, within(1));
        // a light tint of a frame is brightened to white: the picture shows the texture as it is
        assertThat(litFrame.pixel(32, 16)).isEqualTo(0xFF808080);
    }

    @Test
    void aBoxIsLitLikeACube() {
        solidTextures();
        TextureLibrary lit = litLibrary(line("test:wire", 8, "",
            "box;0.0,0.25,0.25,1.0,0.75,0.75;test:blocks/solid_red;test:blocks/solid_green;test:blocks/solid_blue"));
        Texture drawn = lit.texture(name("test:wire", 8, "")).get();
        int left = (int) Math.round(200 * 0.796 * 0.8);
        int right = (int) Math.round(200 * 0.727 * 0.6);

        assertThat(count(drawn, 200, 200, 0, 0, 0, 0)).as("top").isPositive();
        assertThat(count(drawn, 0, 0, left - 1, left + 1, 0, 0)).as("left lit").isPositive();
        assertThat(count(drawn, 0, 0, 0, 0, right - 1, right + 1)).as("right lit").isPositive();
        assertThat(count(drawn, 0, 0, 159, 161, 0, 0)).as("no left of the plain view").isZero();
        assertThat(count(drawn, 0, 0, 0, 0, 119, 121)).as("no right of the plain view").isZero();
    }

    @Test
    void aSpriteIsNotLit() {
        TextureLibrary plain = library(line("test:gadget", 0, "", "sprite;test:items/gadget,test:blocks/glyph#40C080"));
        TextureLibrary lit = litLibrary(line("test:gadget", 0, "", "sprite;test:items/gadget,test:blocks/glyph#40C080"));

        Texture a = plain.texture(name("test:gadget", 0, "")).get();
        Texture b = lit.texture(name("test:gadget", 0, "")).get();

        assertThat(b.width()).isEqualTo(a.width());
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                assertThat(b.pixel(x, y)).as(x + "," + y).isEqualTo(a.pixel(x, y));
            }
        }
    }

    @Test
    void litMultipliesTheColorsKeepsTheAlphaAndStopsAt255() {
        int[] pixels = {0xFF804020, 0x80FFC864, 0x00000000, 0xFF010203};
        Texture texture = new Texture(2, 2, pixels);

        Texture half = InventoryRecipes.lit(texture, 0.5);
        Texture twice = InventoryRecipes.lit(texture, 2.0);

        assertThat(new int[] {half.pixel(0, 0), half.pixel(1, 0), half.pixel(0, 1), half.pixel(1, 1)})
            .containsExactly(0xFF402010, 0x80806432, 0x00000000, 0xFF010102);
        assertThat(new int[] {twice.pixel(0, 0), twice.pixel(1, 0), twice.pixel(0, 1), twice.pixel(1, 1)})
            .containsExactly(0xFFFF8040, 0x80FFFFC8, 0x00000000, 0xFF020406);
        assertThat(InventoryRecipes.lit(texture, 1.0)).as("nothing to do").isSameAs(texture);
        assertThat(texture.pixel(0, 0)).as("the original is not touched").isEqualTo(0xFF804020);
        assertThat(half.width()).isEqualTo(2);
        assertThat(half.height()).isEqualTo(2);
    }

    @Test
    void brightenedMultipliesTheTintsOfALayerCapsThemAndLeavesTheOthersAlone() {
        IconSpec.Layer casing = layer("a:casing");
        IconSpec.Layer blue = IconSpec.Layer.tinted(0x5050FA, "a:wire", "a:wire2");
        IconSpec.Layer frame = IconSpec.Layer.tinted(0xE1DCFF, "a:frame");
        IconSpec.Layer white = IconSpec.Layer.tinted(0xFFFFFF, "a:white");

        List<IconSpec.Layer> result = InventoryRecipes.brightened(Arrays.asList(casing, blue, frame, white), 1.32);

        assertThat(result).hasSize(4);
        assertThat(result.get(0)).as("an untinted layer is the very same").isSameAs(casing);
        assertThat(result.get(1).tint()).isEqualTo(0x6A6AFF);
        assertThat(result.get(1).candidates()).as("with its alternatives").containsExactly("a:wire", "a:wire2");
        assertThat(result.get(2).tint()).as("a light tint ends at white").isEqualTo(0xFFFFFF);
        assertThat(result.get(3)).as("white is white").isSameAs(white);
        List<IconSpec.Layer> nothing = Arrays.asList(casing, white);
        assertThat(InventoryRecipes.brightened(nothing, 1.32)).as("nothing changes").isSameAs(nothing);
        List<IconSpec.Layer> same = Arrays.asList(blue, frame);
        assertThat(InventoryRecipes.brightened(same, 1.0)).isSameAs(same);
        assertThat(blue.tint()).as("the original layer is not touched").isEqualTo(0x5050FA);
    }

    // ------------------------------------------------------------------ limits and failures of the file

    /**
     * Hands out a recipes file of any size the way the real sources do: only as many bytes as were asked for (and
     * counts how many that was, and how often the file was opened). The file is {@code first} and then comment lines,
     * {@code size} bytes in all, which would not fit in memory when {@code size} is a gigabyte.
     */
    private static final class ProbeAssets implements AssetSource {
        final MemoryAssets inner;
        final String first;
        final long size;
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger unlimitedReads = new AtomicInteger();
        volatile int lastLimit = -1;
        volatile long handedOut;

        ProbeAssets(MemoryAssets inner, String first, long size) {
            this.inner = inner;
            this.first = first;
            this.size = size;
        }

        @Override
        public Optional<byte[]> read(String path) {
            if (path.equals(InventoryRecipes.ENTRY)) {
                opens.incrementAndGet();
                unlimitedReads.incrementAndGet();
                return Optional.empty();
            }
            return inner.read(path);
        }

        @Override
        public Optional<byte[]> read(String path, int limit) {
            if (!path.equals(InventoryRecipes.ENTRY)) {
                return inner.read(path, limit);
            }
            opens.incrementAndGet();
            lastLimit = limit;
            int length = (int) Math.min(size, (long) limit + 1);
            byte[] bytes = new byte[length];
            byte[] head = first.getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < length; i++) {
                bytes[i] = i < head.length ? head[i] : (byte) (i % 64 == 63 ? '\n' : '#');
            }
            handedOut = length;
            return Optional.of(bytes);
        }
    }

    @Test
    void aRecipesFileOfMoreThanFourMiBIsRefusedAsAWholeAndNeverReadBeyondTheLimit() {
        assertThat(InventoryRecipes.MAX_ENTRY_BYTES).isEqualTo(4 * 1024 * 1024);
        // a good recipe first, so that parsing what was read would give a picture; and a file of a gigabyte
        ProbeAssets probe = new ProbeAssets(assets, line(MACHINES, 60, "", CUBE_RECIPE) + "\n", 1L << 30);
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = new TextureLibrary(probe, new InventoryRecipes(logger, 1, 1, 1));

        assertThat(library.texture(machine(60))).isEmpty();

        assertThat(probe.unlimitedReads).as("the file is never read without a limit").hasValue(0);
        assertThat(probe.lastLimit).isEqualTo(InventoryRecipes.MAX_ENTRY_BYTES);
        assertThat(probe.handedOut).as("one byte more than the limit is as much as is read")
            .isEqualTo(InventoryRecipes.MAX_ENTRY_BYTES + 1L);
        assertThat(logger.warnings).hasSize(1);
        assertThat(logger.warnings.get(0)).contains("larger than 4 MiB").contains(InventoryRecipes.ENTRY);
    }

    @Test
    void aRecipesFileOfExactlyFourMiBIsRead() {
        ProbeAssets probe = new ProbeAssets(assets, line(MACHINES, 61, "", CUBE_RECIPE) + "\n",
            InventoryRecipes.MAX_ENTRY_BYTES);
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = new TextureLibrary(probe, new InventoryRecipes(logger, 1, 1, 1));

        assertThat(library.texture(machine(61))).isPresent();
        assertThat(logger.warnings).isEmpty();
    }

    @Test
    void aRefusedFileIsNotAskedForAgainByTheNextPicturesAndIsReportedOnce() {
        ProbeAssets probe = new ProbeAssets(assets, line(MACHINES, 62, "", CUBE_RECIPE) + "\n",
            InventoryRecipes.MAX_ENTRY_BYTES + 1L);
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = new TextureLibrary(probe, new InventoryRecipes(logger, 1, 1, 1));

        for (int i = 0; i < 12; i++) {
            assertThat(library.texture(machine(62 + i % 3))).isEmpty();
            assertThat(library.texture(name("test:other", i, ""))).isEmpty();
        }

        assertThat(probe.opens).as("opened once for 24 pictures").hasValue(1);
        assertThat(logger.warnings).hasSize(1);
    }

    @Test
    void aFileThatIsNotThereOrCannotBeReadIsNotAskedForAgainEither() {
        final AtomicInteger opens = new AtomicInteger();
        AssetSource broken = new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                return read(path, AssetSource.MAX_FILE_BYTES);
            }

            @Override
            public Optional<byte[]> read(String path, int limit) {
                if (path.equals(InventoryRecipes.ENTRY)) {
                    opens.incrementAndGet();
                    throw new IllegalStateException("the pack went away");
                }
                return assets.read(path);
            }
        };
        RecordingLogger logger = new RecordingLogger();
        TextureLibrary library = new TextureLibrary(broken, new InventoryRecipes(logger, 1, 1, 1));
        for (int i = 0; i < 5; i++) {
            assertThat(library.texture(machine(i))).isEmpty();
        }
        assertThat(opens).hasValue(1);
        assertThat(logger.warnings).hasSize(1);
        assertThat(logger.warnings.get(0)).contains("could not be read").contains("the pack went away");

        CountingAssets absent = new CountingAssets(assets);
        TextureLibrary without = new TextureLibrary(absent, new InventoryRecipes(PlatformLogger.NOOP));
        for (int i = 0; i < 5; i++) {
            assertThat(without.texture(machine(i))).isEmpty();
        }
        assertThat(absent.recipeReads).hasValue(1);
    }

    /** A logger whose first warning about a line of the file runs out of memory, which is what a huge file would do. */
    private static final class ExhaustedLogger implements PlatformLogger {
        final RecordingLogger inner = new RecordingLogger();
        volatile boolean thrown;

        @Override
        public void info(String message) {
            inner.info(message);
        }

        @Override
        public void warn(String message) {
            if (!thrown && message.contains(", line ")) {
                thrown = true;
                throw new OutOfMemoryError("Java heap space (a test, not a real one)");
            }
            inner.warn(message);
        }

        @Override
        public void error(String message, Throwable error) {
            inner.error(message, error);
        }

        @Override
        public void debug(String message) {
            inner.debug(message);
        }
    }

    @Test
    void runningOutOfMemoryWhileParsingTheFileIsNoRecipesAndNotARenderThatNeverEnds() {
        CountingAssets counting = new CountingAssets(assets);
        counting.inner.add(InventoryRecipes.ENTRY, ("this line is not a recipe\n" + line(MACHINES, 70, "", CUBE_RECIPE) + "\n")
            .getBytes(StandardCharsets.UTF_8));
        ExhaustedLogger logger = new ExhaustedLogger();
        TextureLibrary library = new TextureLibrary(counting, new InventoryRecipes(logger, 1, 1, 1));

        for (int i = 0; i < 4; i++) {
            assertThat(library.texture(machine(70))).as("render " + i).isEmpty();
        }

        assertThat(logger.thrown).isTrue();
        assertThat(counting.recipeReads).as("the file was read and parsed once").hasValue(1);
        assertThat(logger.inner.warnings).hasSize(1);
        assertThat(logger.inner.warnings.get(0)).contains("ran out of memory").contains("no recipe is used");
    }

    @Test
    void onlyTheParsingIsGuardedAgainstOutOfMemoryAndAnyOtherErrorStillGoesUp() {
        AssetSource failing = new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                return read(path, AssetSource.MAX_FILE_BYTES);
            }

            @Override
            public Optional<byte[]> read(String path, int limit) {
                if (path.equals(InventoryRecipes.ENTRY)) {
                    throw new StackOverflowError("not ours to swallow");
                }
                return assets.read(path);
            }
        };
        InventoryRecipes recipes = new InventoryRecipes(PlatformLogger.NOOP, 1, 1, 1);
        TextureLibrary library = new TextureLibrary(failing, recipes);

        assertThat(catchThrowable(() -> recipes.synthesize(machine(1), library))).isInstanceOf(StackOverflowError.class);
    }

    @Test
    void atMostOneHundredThousandRecipesAreKeptAndTheRestIsReportedOnce() {
        assertThat(InventoryRecipes.MAX_RECIPES).isEqualTo(100_000);
        StringBuilder text = new StringBuilder();
        for (int meta = 0; meta <= InventoryRecipes.MAX_RECIPES; meta++) {
            text.append("a:b\t").append(meta).append("\t\tsprite;test:items/gadget\n");
        }
        RecordingLogger logger = new RecordingLogger();

        InventoryRecipes.Table table = InventoryRecipes.parse(text.toString(), logger);

        assertThat(table.size()).isEqualTo(InventoryRecipes.MAX_RECIPES);
        assertThat(table.find("a:b", InventoryRecipes.MAX_RECIPES - 1, "")).isNotNull();
        assertThat(table.find("a:b", InventoryRecipes.MAX_RECIPES, "")).as("the 100,001st").isNull();
        assertThat(logger.warnings).hasSize(1);
        assertThat(logger.warnings.get(0)).contains("more than 100000 recipes").contains("line "
            + (InventoryRecipes.MAX_RECIPES + 1));
    }

    @Test
    void exactlyOneHundredThousandRecipesAreAllKeptWithoutAWarningAndCommentsAndSkippedLinesDoNotCount() {
        StringBuilder text = new StringBuilder("# a comment\n\nnot a recipe\n");
        for (int meta = 0; meta < InventoryRecipes.MAX_RECIPES; meta++) {
            text.append("a:b\t").append(meta).append("\t\tsprite;test:items/gadget\n");
            if (meta % 25_000 == 0) {
                text.append("# comment\nalso not a recipe\n");
            }
        }
        RecordingLogger logger = new RecordingLogger();

        InventoryRecipes.Table table = InventoryRecipes.parse(text.toString(), logger);

        assertThat(table.size()).isEqualTo(InventoryRecipes.MAX_RECIPES);
        assertThat(table.skipped()).isEqualTo(1 + 4);
        assertThat(logger.warnings).noneMatch(w -> w.contains("more than"));
    }

    @Test
    void aLightMustBeAPositiveNumber() {
        for (double light : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThat(catchThrowable(() -> new InventoryRecipes(PlatformLogger.NOOP, light, 1, 1))).as("top " + light)
                .isInstanceOf(IllegalArgumentException.class);
            assertThat(catchThrowable(() -> new InventoryRecipes(PlatformLogger.NOOP, 1, light, 1))).as("left " + light)
                .isInstanceOf(IllegalArgumentException.class);
            assertThat(catchThrowable(() -> new InventoryRecipes(PlatformLogger.NOOP, 1, 1, light))).as("right " + light)
                .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
