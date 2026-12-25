package dev.robothanzo.discordsync.core.item;

import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.text.McColor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassicItemRendererTest {

    private static final ItemRenderOptions BOTH_SEPARATE = new ItemRenderOptions(true, true, false, true, 2, 1);

    private MemoryAssets assets;
    private TextureLibrary library;
    private final ClassicItemRenderer renderer = new ClassicItemRenderer();

    @BeforeEach
    void setUp() {
        assets = new MemoryAssets().font()
            .texture("minecraft:items/sword", 16, 16, 0xFFFF0000)
            .texture("minecraft:items/white", 16, 16, 0xFFFFFFFF)
            .texture("minecraft:blocks/top", 16, 16, 0xFFFF0000)
            .texture("minecraft:blocks/left", 16, 16, 0xFF00FF00)
            .texture("minecraft:blocks/right", 16, 16, 0xFF0000FF);
        library = new TextureLibrary(assets);
    }

    private static ItemSnapshot.Builder sword() {
        return ItemSnapshot.builder("minecraft:diamond_sword", "Sword").rarityColor(McColor.AQUA)
            .tooltipLine("§bSword").tooltipLine("§7Sharp")
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword")));
    }

    private static ImageCodec.Pixels decode(RenderedImage image) throws IOException {
        return ImageCodec.decode(image.png(), 0, 100_000_000);
    }

    private List<RenderedImage> render(ItemSnapshot item, ItemRenderOptions options) throws IOException {
        return renderer.render(item, library, options);
    }

    // ------------------------------------------------------------------ what is produced

    @Test
    void separatePicturesAreAnIconAndATooltip() throws Exception {
        List<RenderedImage> images = render(sword().build(), BOTH_SEPARATE);

        assertThat(images).extracting(RenderedImage::fileName).containsExactly("item.png", "tooltip.png");
        ImageCodec.Pixels icon = decode(images.get(0));
        assertThat(icon.width()).as("16 game pixels at scale 2").isEqualTo(32);
        assertThat(icon.height()).isEqualTo(32);
        assertThat(icon.argb()[16 * 32 + 16]).as("the sprite's color").isEqualTo(0xFFFF0000);
    }

    @Test
    void combiningPutsBothInOnePictureWiderThanEither() throws Exception {
        ItemRenderOptions combined = new ItemRenderOptions(true, true, true, true, 2, 1);

        List<RenderedImage> images = render(sword().build(), combined);

        assertThat(images).extracting(RenderedImage::fileName).containsExactly("item-tooltip.png");
        ImageCodec.Pixels both = decode(images.get(0));
        ImageCodec.Pixels tooltip = decode(render(sword().build(), new ItemRenderOptions(false, true, false, true, 2, 1)).get(0));
        assertThat(both.width()).isGreaterThan(tooltip.width() + 32);
        assertThat(both.height()).isGreaterThanOrEqualTo(tooltip.height());
    }

    @Test
    void theIconAndTheTooltipCanBeAskedForAlone() throws Exception {
        assertThat(render(sword().build(), new ItemRenderOptions(true, false, false, true, 2, 1)))
            .extracting(RenderedImage::fileName).containsExactly("item.png");
        assertThat(render(sword().build(), new ItemRenderOptions(false, true, false, true, 2, 1)))
            .extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void aMissingIconTextureStillGivesTheTooltip() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/nope"))).build();

        List<RenderedImage> images = render(item, new ItemRenderOptions(true, true, true, true, 2, 1));

        assertThat(images).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void anItemWithoutAnIconSpecGivesOnlyTheTooltip() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.none()).build();

        assertThat(render(item, BOTH_SEPARATE)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void withoutAFontNothingCanBeDrawn() {
        TextureLibrary noFont = new TextureLibrary(new MemoryAssets());

        assertThatThrownBy(() -> renderer.render(sword().build(), noFont, BOTH_SEPARATE))
            .isInstanceOf(IOException.class);
    }

    @Test
    void anItemWithNoTooltipLinesFallsBackToItsColoredName() throws Exception {
        ItemSnapshot bare = ItemSnapshot.builder("minecraft:x", "Plain Name").icon(IconSpec.none()).build();

        List<RenderedImage> images = render(bare, new ItemRenderOptions(false, true, false, true, 1, 1));

        // "Plain Name": nine letters at 6 pixels and one space at 4, plus the 8 pixel frame.
        assertThat(decode(images.get(0)).width()).isEqualTo(9 * 6 + 4 + 8);
    }

    // ------------------------------------------------------------------ icon details

    @Test
    void layersAreTintedAndStacked() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(
            IconSpec.Layer.tinted(0xFF8000, "minecraft:items/white"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        assertThat(icon.argb()[8 * 16 + 8]).isEqualTo(0xFFFF8000);
    }

    @Test
    void aTexelTheGamesAlphaTestDropsIsNotDrawn() throws Exception {
        assets.texture("minecraft:items/haze", 16, 16, 0x19FF0000).texture("minecraft:items/mist", 16, 16, 0x1AFF0000);
        ItemSnapshot haze = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/haze"))).build();
        ItemSnapshot mist = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/mist"))).build();
        ItemRenderOptions iconOnly = new ItemRenderOptions(true, false, false, true, 1, 1);

        assertThat(decode(render(haze, iconOnly).get(0)).argb()[8 * 16 + 8] >>> 24).isZero();
        assertThat(decode(render(mist, iconOnly).get(0)).argb()[8 * 16 + 8] >>> 24).isEqualTo(0x1A);
    }

    @Test
    void whatAnItemsRendererWritesIsDrawnOverTheLayersAtSevenTenths() throws Exception {
        ItemRenderOptions iconOnly = new ItemRenderOptions(true, false, false, true, 10, 1);
        IconSpec ammo = IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword")).withLabel("8");

        int[] pixels = decode(render(sword().icon(ammo).build(), iconOnly).get(0)).argb();
        int[] plain = decode(render(sword().build(), iconOnly).get(0)).argb();

        assertThat(pixels).isNotEqualTo(plain);
        // Nothing is written above the line 11.2 pixels down where the text starts, at any column.
        for (int i = 0; i < 112 * 160; i++) {
            assertThat(pixels[i]).isEqualTo(plain[i]);
        }
        assertThat(sword().icon(ammo).build().cacheKey())
            .isNotEqualTo(sword().icon(ammo.withLabel("9")).build().cacheKey());
    }

    @Test
    void aCapturedSpriteHasTheWritingAlready() throws Exception {
        assets.texture("a:inventory/x/1", 16, 16, 0xFF00FF00);
        IconSpec ammo = IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword")).withLabel("8")
            .withFallback(IconSpec.Layer.of("a:inventory/x/1")).preferringFallback();
        ItemRenderOptions iconOnly = new ItemRenderOptions(true, false, false, true, 1, 1);

        assertThat(decode(render(sword().icon(ammo).build(), iconOnly).get(0)).argb()).containsOnly(0xFF00FF00);
    }

    @Test
    void aPackThatHoldsOnlyWhatCannotBeDrawnShowsItsPictureOfExactlyThisStack() throws Exception {
        assets.texture("a:inventory/x/1-nbt", 16, 16, 0xFF00FF00).texture("a:inventory/x/1", 16, 16, 0xFF0000FF);
        TextureLibrary slim = new TextureLibrary(assets, null, true);
        ItemRenderOptions iconOnly = new ItemRenderOptions(true, false, false, true, 1, 1);
        IconSpec drawn = IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"));
        IconSpec exact = drawn.withFallback(IconSpec.Layer.of("a:inventory/x/1-nbt", "a:inventory/x/1"), 1);
        IconSpec plainerOnly = drawn.withFallback(IconSpec.Layer.of("a:inventory/x/1-other", "a:inventory/x/1"), 1);

        assertThat(decode(renderer.render(sword().icon(exact).build(), slim, iconOnly).get(0)).argb())
            .as("the pack's picture of this stack").containsOnly(0xFF00FF00);
        assertThat(decode(renderer.render(sword().icon(plainerOnly).build(), slim, iconOnly).get(0)).argb())
            .as("a picture of a plainer stack does not stand in for what can be drawn").containsOnly(0xFFFF0000);
        assertThat(decode(render(sword().icon(exact).build(), iconOnly).get(0)).argb())
            .as("another pack's pictures come after the textures").containsOnly(0xFFFF0000);
    }

    @Test
    void aMissingOverlayIsSkippedButTheBaseStillDraws() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"),
            IconSpec.Layer.of("minecraft:items/no-overlay"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        assertThat(icon.argb()[8 * 16 + 8]).isEqualTo(0xFFFF0000);
    }

    @Test
    void anOverlayOnlyModTextureStillDraws() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/no-base"),
            IconSpec.Layer.of("minecraft:items/sword"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        assertThat(icon.argb()[8 * 16 + 8]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aLayerTriesItsCandidatesInOrder() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(
            IconSpec.Layer.of("minecraft:items/modded_name", "minecraft:items/other", "minecraft:items/sword"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        assertThat(icon.argb()[8 * 16 + 8]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aCubeIconIsDrawnFromItsThreeFaces() throws Exception {
        ItemSnapshot item = ItemSnapshot.builder("minecraft:stone", "Stone").tooltipLine("Stone")
            .icon(IconSpec.cube(IconSpec.Layer.of("minecraft:blocks/top"), IconSpec.Layer.of("minecraft:blocks/left"),
                IconSpec.Layer.of("minecraft:blocks/right"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 4, 1)).get(0));

        assertThat(icon.width()).isEqualTo(64);
        assertThat(icon.argb()[16 * 64 + 32]).isEqualTo(0xFFFF0000);
        assertThat(icon.argb()[40 * 64 + 16]).isEqualTo(0xFF00A200);
        assertThat(icon.argb()[0]).isZero();
    }

    @Test
    void aTurnedLayerIsDrawnAQuarterTurnRound() throws Exception {
        int[] leftHalf = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                leftHalf[y * 16 + x] = x < 8 ? 0xFFFF0000 : 0xFF0000FF;
            }
        }
        assets.pixels("minecraft:items/halves", 16, 16, leftHalf);
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/halves").turned(1))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        // counter-clockwise: the left half is now the bottom one
        assertThat(icon.argb()[2 * 16 + 8]).isEqualTo(0xFF0000FF);
        assertThat(icon.argb()[13 * 16 + 8]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aMirroredLayerIsDrawnFlipped() throws Exception {
        int[] corner = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                corner[y * 16 + x] = x < 8 && y < 8 ? 0xFFFF0000 : 0xFF0000FF;
            }
        }
        assets.pixels("minecraft:items/corner", 16, 16, corner);
        ItemSnapshot item = sword()
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/corner").mirrored(true, true))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        // the top left corner is now the bottom right one
        assertThat(icon.argb()[13 * 16 + 13]).isEqualTo(0xFFFF0000);
        assertThat(icon.argb()[2 * 16 + 2]).isEqualTo(0xFF0000FF);
        assertThat(icon.argb()[2 * 16 + 13]).isEqualTo(0xFF0000FF);
    }

    @Test
    void aGreyedLayerIsStretchedBeforeItIsTinted() throws Exception {
        int[] halves = new int[16 * 16];
        for (int i = 0; i < halves.length; i++) {
            halves[i] = i % 16 < 8 ? 0xFF200000 : 0xFF400000;
        }
        assets.pixels("minecraft:items/reds", 16, 16, halves);
        ItemSnapshot item = sword()
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/reds").greyed(2).withTint(0x00FF00))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 1, 1)).get(0));

        // the brighter red is grey 13.6 of 255, doubled; the darker keeps half of that
        assertThat(icon.argb()[8 * 16 + 12]).isEqualTo(0xFF001B00);
        assertThat(icon.argb()[8 * 16 + 2]).isEqualTo(0xFF000D00);
    }

    @Test
    void aCubeWithAMissingFaceIsDroppedRatherThanDrawnBroken() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.cube(IconSpec.Layer.of("minecraft:blocks/top"),
            IconSpec.Layer.of("minecraft:blocks/missing"), IconSpec.Layer.of("minecraft:blocks/right"))).build();

        assertThat(render(item, BOTH_SEPARATE)).extracting(RenderedImage::fileName).containsExactly("tooltip.png");
    }

    @Test
    void aCapturedInventorySpriteCanFillInForAnIncompleteCube() throws Exception {
        IconSpec cube = IconSpec.cube(IconSpec.Layer.of("minecraft:blocks/top"),
            IconSpec.Layer.of("minecraft:blocks/missing"), IconSpec.Layer.of("minecraft:blocks/right"));
        ItemSnapshot item = sword().icon(cube.withFallback(IconSpec.Layer.of("minecraft:items/sword"))).build();

        ImageCodec.Pixels icon = decode(render(item, BOTH_SEPARATE).get(0));

        assertThat(icon.argb()[icon.width() / 2 + icon.height() / 2 * icon.width()]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aCapturedInventorySpriteUsesExistingTexturePriority() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))
            .withFallback(IconSpec.Layer.of("minecraft:items/white"))).build();

        ImageCodec.Pixels icon = decode(render(item, BOTH_SEPARATE).get(0));

        assertThat(icon.argb()[icon.width() / 2 + icon.height() / 2 * icon.width()]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aCapturedSpriteWinsOverTheLayersWhenTheItemAsksForIt() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))
            .withFallback(IconSpec.Layer.of("minecraft:items/white")).preferringFallback()).build();

        ImageCodec.Pixels icon = decode(render(item, BOTH_SEPARATE).get(0));

        assertThat(icon.argb()[icon.width() / 2 + icon.height() / 2 * icon.width()]).isEqualTo(0xFFFFFFFF);
    }

    @Test
    void theLayersStillDrawWhenAPreferredSpriteIsNotInstalled() throws Exception {
        ItemSnapshot item = sword().icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))
            .withFallback(IconSpec.Layer.of("minecraft:items/not_captured")).preferringFallback()).build();

        ImageCodec.Pixels icon = decode(render(item, BOTH_SEPARATE).get(0));

        assertThat(icon.argb()[icon.width() / 2 + icon.height() / 2 * icon.width()]).isEqualTo(0xFFFF0000);
    }

    @Test
    void aStackShowsItsCountAndGrowsTheIconToHoldIt() throws Exception {
        ImageCodec.Pixels one = decode(render(sword().build(), new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));
        ImageCodec.Pixels many = decode(render(sword().count(64).build(),
            new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));

        assertThat(one.width()).isEqualTo(32);
        assertThat(many.width()).as("18 game pixels instead of 16").isEqualTo(36);
        // The digits are white glyph blocks in the bottom right, over the red sprite.
        boolean white = false;
        for (int y = 18; y < 36 && !white; y++) {
            for (int x = 16; x < 36; x++) {
                if (many.argb()[y * 36 + x] == 0xFFFFFFFF) {
                    white = true;
                    break;
                }
            }
        }
        assertThat(white).isTrue();
    }

    @Test
    void aDamagedToolGetsTheGreenToRedDurabilityBar() throws Exception {
        ImageCodec.Pixels icon = decode(render(sword().damage(0.5).build(),
            new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));

        // Vanilla: color (255-k, k, 0) with k = round(255 - damage * 255) = 128, drawn at (2, 13) in game pixels.
        assertThat(icon.argb()[26 * 32 + 4]).isEqualTo(0xFF7F8000);
        assertThat(icon.argb()[26 * 32 + 3]).as("left of the bar").isEqualTo(0xFFFF0000);
    }

    @Test
    void anUndamagedToolHasNoBar() throws Exception {
        ImageCodec.Pixels icon = decode(render(sword().damage(0).build(),
            new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));

        assertThat(icon.argb()[26 * 32 + 4]).isEqualTo(0xFFFF0000);
    }

    @Test
    void anEnchantedItemShimmersAndAPlainOneDoesNot() throws Exception {
        ImageCodec.Pixels plain = decode(render(sword().build(), new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));
        ImageCodec.Pixels glinting = decode(render(sword().glint(true).build(),
            new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));

        assertThat(glinting.argb()[16 * 32 + 16]).isNotEqualTo(plain.argb()[16 * 32 + 16]);
        assertThat(glinting.argb()[16 * 32 + 16] >> 16 & 0xFF).as("purple glint only adds light").isGreaterThanOrEqualTo(0xFF);
    }

    @Test
    void theGlintOnlyCoversWhatTheItemCovers() throws Exception {
        int[] halfClear = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 8; x < 16; x++) {
                halfClear[y * 16 + x] = 0xFFFF0000;
            }
        }
        assets.pixels("minecraft:items/half", 16, 16, halfClear);
        ItemSnapshot item = sword().glint(true).icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/half"))).build();

        ImageCodec.Pixels icon = decode(render(item, new ItemRenderOptions(true, false, false, true, 2, 1)).get(0));

        assertThat(icon.argb()[16 * 32 + 4]).as("the clear half stays clear").isZero();
        assertThat(icon.argb()[16 * 32 + 28] >>> 24).as("the covered half stays opaque").isEqualTo(255);
    }

    // ------------------------------------------------------------------ mod name

    private int tooltipHeight(ItemSnapshot item, boolean showMod) throws IOException {
        return decode(render(item, new ItemRenderOptions(false, true, false, showMod, 1, 1)).get(0)).height();
    }

    @Test
    void aModdedItemGetsTheModNameAsALastLine() throws Exception {
        ItemSnapshot vanilla = sword().build();
        ItemSnapshot modded = sword().modName("Example Mod").build();

        assertThat(tooltipHeight(modded, true)).as("one more line: 2 + 10 + 8 vs 2 + 8").isEqualTo(tooltipHeight(vanilla, true) + 10);
    }

    @Test
    void aVanillaItemHasNoModLine() throws Exception {
        assertThat(tooltipHeight(sword().modName("").build(), true)).isEqualTo(tooltipHeight(sword().build(), true));
    }

    @Test
    void theModLineCanBeTurnedOff() throws Exception {
        ItemSnapshot modded = sword().modName("Example Mod").build();

        assertThat(tooltipHeight(modded, false)).isEqualTo(tooltipHeight(sword().build(), false));
    }

    @Test
    void theModNameIsDrawnBlueAndItalic() throws Exception {
        // One glyph-block font: the mod line "X" in blue italics, with the text starting at (4, 4 + 12).
        ItemSnapshot modded = ItemSnapshot.builder("mod:x", "X").tooltipLine("§fX").modName("X").build();

        ImageCodec.Pixels tooltip = decode(render(modded, new ItemRenderOptions(false, true, false, true, 1, 1)).get(0));

        boolean blue = false;
        for (int y = 16; y < 24; y++) {
            for (int x = 0; x < tooltip.width(); x++) {
                if (tooltip.argb()[y * tooltip.width() + x] == 0xFF5555FF) { // McColor.BLUE
                    blue = true;
                }
            }
        }
        assertThat(blue).isTrue();
    }

    @Test
    void theModNameParticipatesInTheCacheKey() {
        assertThat(sword().modName("A").build().cacheKey()).isNotEqualTo(sword().modName("B").build().cacheKey());
        assertThat(sword().build().cacheKey()).isEqualTo(sword().build().cacheKey());
        IconSpec layers = IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"));
        assertThat(sword().icon(layers.withFallback(IconSpec.Layer.of("a:inventory/x/1"))).build().cacheKey())
            .as("the captured sprite is part of what is drawn")
            .isNotEqualTo(sword().icon(layers.withFallback(IconSpec.Layer.of("a:inventory/x/2"))).build().cacheKey());
        assertThat(sword().icon(layers.withFallback(IconSpec.Layer.of("a:inventory/x/1")).preferringFallback()).build()
            .cacheKey()).isNotEqualTo(sword().icon(layers.withFallback(IconSpec.Layer.of("a:inventory/x/1"))).build()
            .cacheKey());
    }
}
