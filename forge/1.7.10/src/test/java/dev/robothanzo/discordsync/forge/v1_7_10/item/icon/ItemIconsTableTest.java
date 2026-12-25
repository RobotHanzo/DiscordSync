package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The vanilla block table, tested without a running game: it is plain data keyed by registry name and damage value.
 * (The code that reads names off real {@code Item}/{@code Block} objects is exercised by the smoke test, which boots a
 * real server.)
 */
class ItemIconsTableTest {

    /** The texture a flat sprite uses, or the three faces of a cube joined with spaces. */
    private static String describe(IconSpec spec) {
        List<String> parts = new ArrayList<String>();
        for (List<IconSpec.Layer> face : spec.faces()) {
            StringBuilder sb = new StringBuilder();
            for (IconSpec.Layer layer : face) {
                sb.append(sb.length() == 0 ? "" : "+").append(layer);
            }
            parts.add(sb.toString());
        }
        return String.join(" ", parts);
    }

    private static IconSpec block(String name, int meta) {
        IconSpec spec = ItemIcons.vanillaBlock(name, meta);
        assertThat(spec).as(name + "/" + meta).isNotNull();
        return spec;
    }

    @Test
    void woolFollowsTheColorOrderOfItsDamageValue() {
        assertThat(describe(block("wool", 0))).isEqualTo(
            "minecraft:blocks/wool_colored_white minecraft:blocks/wool_colored_white minecraft:blocks/wool_colored_white");
        assertThat(describe(block("wool", 14))).contains("wool_colored_red");
        assertThat(describe(block("wool", 15))).contains("wool_colored_black");
        assertThat(describe(block("stained_hardened_clay", 1))).contains("hardened_clay_stained_orange");
        assertThat(describe(block("stained_glass", 11))).contains("glass_blue");
        assertThat(describe(block("carpet", 5))).contains("wool_colored_lime");
        assertThat(block("carpet", 5).cubeHeight()).isLessThan(0.1);
    }

    @Test
    void logsHaveADifferentTopAndTheirWoodOfTheDamageValue() {
        IconSpec birch = block("log", 2);

        assertThat(birch.faces().get(0).get(0).texture()).isEqualTo("minecraft:blocks/log_birch_top");
        assertThat(birch.faces().get(1).get(0).texture()).isEqualTo("minecraft:blocks/log_birch");
        assertThat(describe(block("log", 6))).as("the upper bits are the rotation").contains("log_birch");
        assertThat(describe(block("log2", 1))).contains("log_big_oak");
        assertThat(describe(block("planks", 5))).contains("planks_big_oak");
    }

    @Test
    void leavesAreTintedWithTheirFoliageColor() {
        assertThat(block("leaves", 0).faces().get(0).get(0).tint()).isEqualTo(ItemIcons.FOLIAGE);
        assertThat(block("leaves", 1).faces().get(0).get(0).tint()).isEqualTo(ItemIcons.FOLIAGE_SPRUCE);
        assertThat(block("leaves", 2).faces().get(0).get(0).tint()).isEqualTo(ItemIcons.FOLIAGE_BIRCH);
        assertThat(describe(block("leaves2", 0))).contains("leaves_acacia");
    }

    @Test
    void aGrassBlockHasAGreenTopAndASideWithAGreenOverlay() {
        IconSpec grass = block("grass", 0);

        assertThat(grass.faces().get(0).get(0).tint()).isEqualTo(ItemIcons.GRASS);
        assertThat(grass.faces().get(1)).hasSize(2);
        assertThat(grass.faces().get(1).get(1).texture()).isEqualTo("minecraft:blocks/grass_side_overlay");
        assertThat(grass.faces().get(1).get(1).tint()).isEqualTo(ItemIcons.GRASS);
        assertThat(grass.faces().get(1).get(0).tint()).as("the dirt part is not tinted").isEqualTo(-1);
    }

    @Test
    void slabsAreHalfHeightAndDoubleSlabsFull() {
        assertThat(describe(block("stone_slab", 3))).contains("cobblestone");
        assertThat(block("stone_slab", 3).cubeHeight()).isEqualTo(0.5);
        assertThat(block("stone_slab", 11).cubeHeight()).as("bit 8 means the upper half, same item").isEqualTo(0.5);
        assertThat(block("double_stone_slab", 0).cubeHeight()).isEqualTo(1.0);
        assertThat(block("wooden_slab", 2).cubeHeight()).isEqualTo(0.5);
        assertThat(describe(block("wooden_slab", 2))).contains("planks_birch");
    }

    @Test
    void plantsAreFlatSprites() {
        assertThat(block("sapling", 1).kind()).isEqualTo(IconSpec.Kind.SPRITE);
        assertThat(describe(block("sapling", 1))).contains("sapling_spruce");
        assertThat(describe(block("red_flower", 2))).contains("flower_allium");
        assertThat(describe(block("yellow_flower", 0))).contains("flower_dandelion");
        assertThat(block("tallgrass", 1).faces().get(0).get(0).tint()).isEqualTo(ItemIcons.GRASS);
        assertThat(describe(block("tallgrass", 2))).contains("fern");
        assertThat(block("waterlily", 0).faces().get(0).get(0).tint()).isEqualTo(ItemIcons.LILY_PAD);
        assertThat(describe(block("stained_glass_pane", 3))).contains("glass_light_blue");
    }

    @Test
    void blocksWithSpecialFacesGetThem() {
        // the game forces metadata 3 for a furnace in the inventory, so its front is the face towards the south: the left one
        assertThat(describe(block("furnace", 0))).isEqualTo("minecraft:blocks/furnace_top minecraft:blocks/furnace_front_off "
            + "minecraft:blocks/furnace_side");
        assertThat(describe(block("quartz_block", 2))).contains("quartz_block_lines_top").contains("quartz_block_lines");
        assertThat(describe(block("sandstone", 1))).contains("sandstone_carved").contains("sandstone_top");
        assertThat(describe(block("dirt", 2))).contains("dirt_podzol_top");
        assertThat(describe(block("dirt", 0))).doesNotContain("podzol");
        assertThat(describe(block("bookshelf", 0))).contains("planks_oak").contains("bookshelf");
        assertThat(describe(block("lit_pumpkin", 0))).contains("pumpkin_face_on");
        assertThat(describe(block("dispenser", 0))).contains("dispenser_front_horizontal");
        assertThat(describe(block("dropper", 0))).contains("dropper_front_horizontal");
    }

    @Test
    void hugeMushroomsButtonsAndTheHopperAreCovered() {
        // the item is the block of pores; the capped kinds are other metadata
        assertThat(describe(block("red_mushroom_block", 0))).contains("mushroom_block_inside");
        assertThat(describe(block("red_mushroom_block", 14))).contains("mushroom_block_skin_red");
        assertThat(describe(block("brown_mushroom_block", 14))).contains("mushroom_block_skin_brown");
        assertThat(block("stone_button", 0).cubeHeight()).isEqualTo(0.25);
        assertThat(describe(block("wooden_button", 0))).contains("planks_oak");
        assertThat(describe(block("hopper", 0))).isEqualTo("minecraft:items/hopper");
    }

    @Test
    void stairsAreShownAsTheBlockTheyAreMadeOf() {
        assertThat(describe(block("stone_stairs", 0))).contains("cobblestone");
        assertThat(describe(block("oak_stairs", 0))).contains("planks_oak");
        assertThat(describe(block("dark_oak_stairs", 0))).contains("planks_big_oak");
        assertThat(describe(block("sandstone_stairs", 0))).contains("sandstone_top");
    }

    @Test
    void chestsAreDrawnAsTheModelOfTheGamesRendererFromItsSheet() {
        String[][] sheets = {{"chest", "normal"}, {"trapped_chest", "trapped"}, {"ender_chest", "ender"}};
        for (String[] sheet : sheets) {
            IconSpec chest = block(sheet[0], 0);

            assertThat(chest.kind()).as(sheet[0]).isEqualTo(IconSpec.Kind.MODEL);
            assertThat(chest.boxes()).as("base, lid and latch").hasSize(3);
            assertThat(chest.boxes().get(0).layers(IconSpec.Face.SOUTH).get(0).candidates())
                .containsExactly("minecraft:entity/chest/" + sheet[1]);
        }
    }

    @Test
    void anAnvilIsItsFourBoxesWithTheTopOfItsDamage() {
        for (int damage = 0; damage < 3; damage++) {
            IconSpec anvil = block("anvil", damage);

            assertThat(anvil.kind()).isEqualTo(IconSpec.Kind.MODEL);
            assertThat(anvil.boxes()).hasSize(4);
            assertThat(anvil.boxes().get(3).layers(IconSpec.Face.UP).get(0).candidates())
                .containsExactly("minecraft:blocks/anvil_top_damaged_" + damage);
        }
    }

    @Test
    void anUnknownBlockFallsThroughToTheGenericRules() {
        assertThat(ItemIcons.vanillaBlock("stone", 0)).as("plain blocks use their own texture name").isNull();
        assertThat(ItemIcons.vanillaBlock("examplemod_machine", 0)).isNull();
    }

    @Test
    void anOutOfRangeDamageValueNeverThrows() {
        for (String name : new String[] {"wool", "log", "planks", "leaves", "stone_slab", "red_flower", "sapling",
            "quartz_block", "double_plant", "stonebrick"}) {
            for (int meta : new int[] {-1, 0, 15, 16, 32767}) {
                assertThat(ItemIcons.vanillaBlock(name, meta)).as(name + "/" + meta).isNotNull();
            }
        }
    }

    // ------------------------------------------------------------------ against the real game's textures (opt-in)

    /**
     * Every texture the table names must exist in the real 1.7.10 client jar. Opt-in because the jar is Mojang's: set
     * {@code DISCORDSYNC_CLIENT_JAR} to {@code 1.7.10.jar} from a launcher, or to the {@code client-1.7.10.jar} the mod
     * downloads.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "DISCORDSYNC_CLIENT_JAR", matches = ".+")
    void everyTextureTheTableNamesExistsInTheRealClientJar() throws Exception {
        String[] names = {"grass", "dirt", "planks", "log", "log2", "leaves", "leaves2", "sapling", "sand", "sandstone",
            "tallgrass", "vine", "waterlily", "wool", "carpet", "stained_hardened_clay", "stained_glass",
            "stained_glass_pane", "glass_pane", "yellow_flower", "red_flower", "double_plant", "stonebrick",
            "monster_egg", "cobblestone_wall", "quartz_block", "stone_slab", "double_stone_slab", "wooden_slab",
            "double_wooden_slab", "furnace", "lit_furnace", "dispenser", "dropper", "bookshelf", "lit_pumpkin", "piston",
            "sticky_piston", "enchanting_table", "end_portal_frame", "farmland", "snow_layer", "trapdoor",
            "wooden_pressure_plate", "stone_pressure_plate", "light_weighted_pressure_plate",
            "heavy_weighted_pressure_plate", "fence", "fence_gate", "nether_brick_fence", "oak_stairs", "spruce_stairs",
            "birch_stairs", "jungle_stairs", "acacia_stairs", "dark_oak_stairs", "stone_stairs", "brick_stairs",
            "stone_brick_stairs", "nether_brick_stairs", "sandstone_stairs", "quartz_stairs", "red_mushroom_block",
            "brown_mushroom_block", "stone_button", "wooden_button", "hopper"};
        List<String> missing = new ArrayList<String>();
        try (ZipFile jar = new ZipFile(new File(System.getenv("DISCORDSYNC_CLIENT_JAR")))) {
            for (String name : names) {
                for (int meta = 0; meta < 16; meta++) {
                    IconSpec spec = ItemIcons.vanillaBlock(name, meta);
                    if (spec == null || spec.kind() == IconSpec.Kind.NONE) {
                        continue;
                    }
                    for (List<IconSpec.Layer> face : spec.faces()) {
                        for (IconSpec.Layer layer : face) {
                            boolean found = false;
                            for (String candidate : layer.candidates()) {
                                int colon = candidate.indexOf(':');
                                found |= jar.getEntry("assets/" + candidate.substring(0, colon) + "/textures/"
                                    + candidate.substring(colon + 1) + ".png") != null;
                            }
                            if (!found) {
                                missing.add(name + "/" + meta + " " + layer);
                            }
                        }
                    }
                }
            }
        }

        assertThat(missing).isEmpty();
    }
}
