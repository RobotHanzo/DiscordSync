package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.item.ClassicItemRenderer;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.ItemRenderOptions;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.RenderedImage;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.item.IconSpec.Face;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.ExtraUtilitiesMicroblockIcons.Key;
import dev.robothanzo.discordsync.forge.v1_7_10.item.icon.MicroblockModels.Variant;
import codechicken.microblock.BlockMicroMaterial;
import codechicken.microblock.GrassMicroMaterial;
import codechicken.microblock.MicroMaterialRegistry;
import codechicken.microblock.MissingMicroMaterial;
import codechicken.microblock.TopMicroMaterial;
import net.minecraft.block.Block;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** Working out the material of an ExtraUtilities microblock from its key, and what is drawn from it. */
class ExtraUtilitiesMicroblockIconsTest {

    private static Predicate<String> blocks(String... names) {
        Set<String> known = new HashSet<String>(Arrays.asList(names));
        return known::contains;
    }

    private static final Predicate<String> BLOCKS = blocks("minecraft:stone", "minecraft:planks", "minecraft:log",
        "gregtech:gt.blockcasings2", "gregtech:gt.blockcasings", "gregtech:gt.blockores_1", "ExtraTrees:planks",
        "thing", "thing_2", "other_4", "other", "chisel:marble", "Natura:Planks", "Forestry:logsFireproof",
        "ProjRed|Illumination:projectred.illumination.lamp", "bartworks:bw.werkstoffblocks.01",
        "chisel:hardened_clay_magenta2");

    // ------------------------------------------------------------------ keys

    @Test
    void aKeyWithoutASuffixIsTheBlockAtMetaZero() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:stone", BLOCKS))
            .isEqualTo(new Key("minecraft:stone", 0));
    }

    @Test
    void theSuffixIsTheMeta() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_1", BLOCKS))
            .isEqualTo(new Key("minecraft:planks", 1));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:log_15", BLOCKS))
            .isEqualTo(new Key("minecraft:log", 15));
    }

    @Test
    void aBlockNameEndingInADigitKeepsItsDigit() {
        // gt.blockcasings2 at meta 3, not gt.blockcasings at meta 2 and a stray 3
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("gregtech:gt.blockcasings2_3", BLOCKS))
            .isEqualTo(new Key("gregtech:gt.blockcasings2", 3));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("gregtech:gt.blockcasings2", BLOCKS))
            .isEqualTo(new Key("gregtech:gt.blockcasings2", 0));
        // the name is a block of its own in the registry
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("gregtech:gt.blockores_1", BLOCKS))
            .isEqualTo(new Key("gregtech:gt.blockores_1", 0));
    }

    @Test
    void theWholeKeyIsTriedAsABlockNameBeforeItIsSplit() {
        // both "thing_2" as a block and "thing" at meta 2 are possible: the block that exists under that name wins
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("thing_2", BLOCKS)).isEqualTo(new Key("thing_2", 0));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("thing_3", BLOCKS)).isEqualTo(new Key("thing", 3));
        // and only the last underscore splits
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("other_4_7", BLOCKS)).isEqualTo(new Key("other_4", 7));
    }

    @Test
    void aMetaIsWrittenWithoutLeadingZeroOrSignAndFitsAShort() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_0", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_01", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_007", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_1a", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_-1", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_+1", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_32767", BLOCKS))
            .isEqualTo(new Key("minecraft:planks", 32767));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_32768", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_123456", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_99999999999", BLOCKS)).isNull();
    }

    /** What the capture has: suffixes 16 to 96 on ExtraTrees, Forestry, BartWorks and ProjectRed blocks. */
    @Test
    void aMetaIsNotLimitedToTheFourBitsOfAPlacedBlock() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("ExtraTrees:planks_29", BLOCKS))
            .isEqualTo(new Key("ExtraTrees:planks", 29));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("Forestry:logsFireproof_26", BLOCKS))
            .isEqualTo(new Key("Forestry:logsFireproof", 26));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("ProjRed|Illumination:projectred.illumination.lamp_18", BLOCKS))
            .isEqualTo(new Key("ProjRed|Illumination:projectred.illumination.lamp", 18));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:log_16", BLOCKS)).isEqualTo(new Key("minecraft:log", 16));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:log_96", BLOCKS)).isEqualTo(new Key("minecraft:log", 96));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:log_1000", BLOCKS))
            .isEqualTo(new Key("minecraft:log", 1000));
    }

    @Test
    void aBlockNameThatEndsInDigitsAfterADotOrALetterKeepsThemWithAHighMeta() {
        // BartWorks: the block is bw.werkstoffblocks.01 and its meta is 25
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("bartworks:bw.werkstoffblocks.01_25", BLOCKS))
            .isEqualTo(new Key("bartworks:bw.werkstoffblocks.01", 25));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("bartworks:bw.werkstoffblocks.01", BLOCKS))
            .isEqualTo(new Key("bartworks:bw.werkstoffblocks.01", 0));
        // chisel: hardened_clay_magenta2 at meta 7, and a block that is itself called name_<digits> at a high meta
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("chisel:hardened_clay_magenta2_7", BLOCKS))
            .isEqualTo(new Key("chisel:hardened_clay_magenta2", 7));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("other_4_77", BLOCKS)).isEqualTo(new Key("other_4", 77));
        // the digits of the name are not the meta of a shorter name
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("gregtech:gt.blockcasings2_20", BLOCKS))
            .isEqualTo(new Key("gregtech:gt.blockcasings2", 20));
    }

    @Test
    void aKeyThatIsBothABlockAndAPrefixWithAMetaIsTheBlock() {
        // "thing_2" exists as a block, and so does "thing": the whole name wins, at any size of suffix
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("thing_2", BLOCKS)).isEqualTo(new Key("thing_2", 0));
        Predicate<String> both = blocks("big", "big_40");
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("big_40", both)).isEqualTo(new Key("big_40", 0));
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("big_41", both)).isEqualTo(new Key("big", 41));
    }

    @Test
    void aKeyWhoseBlockIsNotRegisteredIsNotParsedToANonExistingBlock() {
        // parsing only ever returns a registered block: a high meta on an unknown block is null, not "unknown_40"
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("unknown_40", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:planks_1_3", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("tile.extrautils:color_stone_5", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("Natura:Planks_2_", BLOCKS)).isNull();
    }

    @Test
    void anUnknownMaterialIsNull() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:nothing", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:nothing_3", BLOCKS)).isNull();
        // the old style keys are unlocalised names, which only ForgeMultipart can map back to a block
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("tile.cloth_3", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("tile.extrautils:color_stone_5", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("forgemicroblock:missing", BLOCKS)).isNull();
    }

    @Test
    void oddKeysAreNull() {
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey(null, BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("_3", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("minecraft:stone_", BLOCKS)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.parseKey("_", BLOCKS)).isNull();
    }

    @Test
    void theRegistryIsThatOfTheMod() {
        assertThat(ExtraUtilitiesMicroblockIcons.is("ExtraUtilities:microblocks")).isTrue();
        assertThat(ExtraUtilitiesMicroblockIcons.is("ExtraUtilities:cobblegen")).isFalse();
        assertThat(ExtraUtilitiesMicroblockIcons.is("BuildCraft|Transport:pipeFacade")).isFalse();
    }

    // ------------------------------------------------------------------ ForgeMultipart, by reflection

    private static final Block WOOL = new Block(net.minecraft.block.material.Material.cloth) {
    };

    @Test
    void forgeMultipartExplainsTheKeysTheRegistryCannot() {
        MicroMaterialRegistry.MATERIALS.clear();
        MicroMaterialRegistry.MATERIALS.put("tile.cloth_3", new BlockMicroMaterial(WOOL, 3));
        ExtraUtilitiesMicroblockIcons.Material material = ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("tile.cloth_3");
        assertThat(material).isNotNull();
        assertThat(material.block).isSameAs(WOOL);
        assertThat(material.meta).isEqualTo(3);
        assertThat(material.variant).isEqualTo(Variant.PLAIN);
        assertThat(material.colour).isEqualTo(-1);
    }

    @Test
    void theClassOfAMaterialPicksTheVariant() {
        MicroMaterialRegistry.MATERIALS.clear();
        MicroMaterialRegistry.MATERIALS.put("g", new GrassMicroMaterial(WOOL, 0));
        MicroMaterialRegistry.MATERIALS.put("m", new TopMicroMaterial(WOOL, 0));
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("g").variant).isEqualTo(Variant.GRASS);
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("m").variant).isEqualTo(Variant.PINNED_SIDES);
    }

    @Test
    void aMaterialForgeMultipartDoesNotKnowOrHasLostIsNotDrawn() {
        MicroMaterialRegistry.MATERIALS.clear();
        MicroMaterialRegistry.MATERIALS.put("forgemicroblock:missing", new MissingMicroMaterial(WOOL, 0));
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("forgemicroblock:missing")).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("nobody:knows")).isNull();
        MicroMaterialRegistry.MATERIALS.put("broken", new BlockMicroMaterial(null, 0));
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("broken")).isNull();
        MicroMaterialRegistry.MATERIALS.put("throws", new BlockMicroMaterial(WOOL, 0) {
            @Override
            public int meta() {
                throw new IllegalStateException("not today");
            }
        });
        assertThat(ExtraUtilitiesMicroblockIcons.forgeMultipartMaterial("throws")).isNull();
    }

    // ------------------------------------------------------------------ drawing

    private static final IconSpec STONE = IconSpec.cube(Layer.of("minecraft:blocks/stone"),
        Layer.of("minecraft:blocks/stone"), Layer.of("minecraft:blocks/stone"));

    @Test
    void aHostIconWithoutFacesIsNotDrawn() {
        assertThat(ExtraUtilitiesMicroblockIcons.draw(0, IconSpec.none(), Variant.PLAIN, -1, false)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.draw(0, null, Variant.PLAIN, -1, false)).isNull();
        assertThat(ExtraUtilitiesMicroblockIcons.draw(9, STONE, Variant.PLAIN, -1, false)).isNull();
    }

    @Test
    void aMaterialsOwnColourTintsEverything() {
        IconSpec icon = ExtraUtilitiesMicroblockIcons.draw(2, STONE, Variant.PLAIN, 0x336699, false);
        Layer top = icon.boxes().get(0).layers(Face.UP).get(0);
        // white * 0x336699 * the light of the top
        assertThat(top.tint() >> 16 & 0xFF).isGreaterThan(0x33).isLessThanOrEqualTo(0xFF);
        assertThat(top.tint() & 0xFF).isGreaterThan(top.tint() >> 16 & 0xFF);
    }

    @Test
    void leavesTakeTheColourOfTheFoliageMapAndNotTheOneOfTheirItem() {
        Layer oak = Layer.tinted(0x48B518, "minecraft:blocks/leaves_oak");
        IconSpec leaves = IconSpec.cube(java.util.Collections.singletonList(oak), java.util.Collections.singletonList(oak),
            java.util.Collections.singletonList(oak), 1.0);
        Layer south = ExtraUtilitiesMicroblockIcons.draw(0, leaves, Variant.PLAIN, -1, true).boxes().get(0)
            .layers(Face.SOUTH).get(0);
        Layer item = ExtraUtilitiesMicroblockIcons.draw(0, leaves, Variant.PLAIN, -1, false).boxes().get(0)
            .layers(Face.SOUTH).get(0);
        double light = MicroblockModels.SOUTH_LIGHT / 0.8;
        assertThat(south.tint() >> 8 & 0xFF).isEqualTo((int) Math.round(0xAB * light));
        assertThat(item.tint() >> 8 & 0xFF).isEqualTo((int) Math.round(0xB5 * light));
    }

    // ------------------------------------------------------------------ the captured picture wins when the pack has one

    /** A pack of solid-colour textures. */
    private static final class Pack implements AssetSource {
        private final Map<String, byte[]> files = new HashMap<String, byte[]>();

        Pack texture(String location, int argb) throws IOException {
            int[] pixels = new int[16 * 16];
            Arrays.fill(pixels, argb);
            files.put(TextureLibrary.pathOf(location), ImageCodec.encodePng(pixels, 16, 16));
            return this;
        }

        /** The renderer always loads the font, even for an icon alone. */
        Pack font() throws IOException {
            int[] sheet = new int[128 * 128];
            for (int c = 33; c < 127; c++) {
                for (int y = 0; y < 7; y++) {
                    for (int x = 0; x < 5; x++) {
                        sheet[(c / 16 * 8 + y) * 128 + c % 16 * 8 + x] = 0xFFFFFFFF;
                    }
                }
            }
            files.put(TextureLibrary.pathOf("minecraft:font/ascii"), ImageCodec.encodePng(sheet, 128, 128));
            return this;
        }

        @Override
        public Optional<byte[]> read(String path) {
            return Optional.ofNullable(files.get(path));
        }
    }

    private static final ItemRenderOptions ICON_ONLY = new ItemRenderOptions(true, false, false, true, 4, 1);
    private static final IconSpec.Layer CAPTURED = IconSpec.Layer.of("minecraft:items/captured");

    private static Pack hostPack() throws IOException {
        return new Pack().font().texture("minecraft:blocks/stone", 0xFFFF0000).texture("minecraft:blocks/wool_colored_white", 0xFFFFFFFF);
    }

    private static ImageCodec.Pixels render(IconSpec icon, AssetSource pack) throws IOException {
        ItemSnapshot item = ItemSnapshot.builder("ExtraUtilities:microblocks", "Microblock").icon(icon).build();
        List<RenderedImage> images = new ClassicItemRenderer().render(item, new TextureLibrary(pack), ICON_ONLY);
        assertThat(images).hasSize(1);
        return ImageCodec.decode(images.get(0).png(), 0, 100_000_000);
    }

    @Test
    void theModelPrefersTheCapturedPictureOfThePack() {
        IconSpec model = ExtraUtilitiesMicroblockIcons.draw(0, STONE, Variant.PLAIN, -1, false);
        assertThat(model.kind()).isEqualTo(IconSpec.Kind.MODEL);
        assertThat(model.fallbackFirst()).isTrue();
        // the fallback the caller adds (InventoryIconPaths.fallback) must not undo that
        assertThat(model.withFallback(CAPTURED).fallbackFirst()).isTrue();
    }

    @Test
    void aPackWithThePictureShowsThePictureAndNotTheModel() throws IOException {
        // the pack has the captured picture (full pack): exactly what the previous release drew
        Pack pack = hostPack().texture("minecraft:items/captured", 0xFFFFFF00);
        for (int shape = 0; shape <= 2; shape++) {
            IconSpec icon = ExtraUtilitiesMicroblockIcons.draw(shape, IconSpec.cube(Layer.of("minecraft:blocks/stone"),
                Layer.of("minecraft:blocks/stone"), Layer.of("minecraft:blocks/stone")), Variant.PLAIN, -1, false)
                .withFallback(CAPTURED);
            int[] argb = render(icon, pack).argb();
            for (int pixel : argb) {
                if (pixel >>> 24 != 0) {
                    assertThat(pixel).as("shape " + shape).isEqualTo(0xFFFFFF00);
                }
            }
            assertThat(argb[32 * 64 + 32] >>> 24).isEqualTo(255);
        }
    }

    @Test
    void aPackWithoutThePictureShowsTheModel() throws IOException {
        Pack pack = hostPack(); // no minecraft:items/captured
        IconSpec icon = ExtraUtilitiesMicroblockIcons.draw(2, STONE, Variant.PLAIN, -1, false).withFallback(CAPTURED);
        int[] argb = render(icon, pack).argb();
        int red = 0;
        for (int pixel : argb) {
            if (pixel >>> 24 == 255) {
                // a red host, lit: no green, no blue
                assertThat(pixel >> 8 & 0xFF).isEqualTo(0);
                assertThat(pixel & 0xFF).isEqualTo(0);
                assertThat(pixel >> 16 & 0xFF).isGreaterThan(0);
                red++;
            }
        }
        assertThat(red).isGreaterThan(300);
        // a wall is not the whole slot: the corner stays clear
        assertThat(argb[0] >>> 24).isEqualTo(0);
    }

    @Test
    void aPackWithNeitherThePictureNorTheHostTexturesDrawsNothing() throws IOException {
        IconSpec icon = ExtraUtilitiesMicroblockIcons.draw(1, STONE, Variant.PLAIN, -1, false).withFallback(CAPTURED);
        ItemSnapshot item = ItemSnapshot.builder("ExtraUtilities:microblocks", "Microblock").icon(icon).build();
        List<RenderedImage> images = new ClassicItemRenderer().render(item, new TextureLibrary(new Pack().font()), ICON_ONLY);
        assertThat(images).isEmpty();
    }
}
