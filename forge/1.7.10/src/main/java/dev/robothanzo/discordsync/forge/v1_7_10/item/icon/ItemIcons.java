package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.relauncher.ReflectionHelper;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityList;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.PotionHelper;

import java.io.File;
import java.lang.reflect.Field;
import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Works out which textures make up an item's inventory icon in 1.7.10.
 *
 * <p>On a dedicated server the game cannot tell us: {@code Item.getIconIndex}, {@code Block.getIcon} and the icon
 * fields are client-only and stripped. What is left is the texture <i>name</i> each item and block was constructed with
 * ({@code Item.iconString}, {@code Block.textureName}), the block's render type, and the knowledge of how vanilla
 * builds its variants. So this is three layers, most specific first:
 * <ol>
 *   <li>vanilla items and blocks whose icon depends on their damage value or has special layers (dyes, potions,
 *       spawn eggs, leather armor, logs, wool...), spelled out in tables;</li>
 *   <li>blocks drawn as flat sprites (torches, flowers, rails...) or as a cube whose faces follow vanilla's
 *       {@code _top}/{@code _side}/{@code _front} naming;</li>
 *   <li>everything else, which mods use: the texture name the item was built with, then names derived from its
 *       registry name, all looked up in the mod's own resources.</li>
 * </ol>
 * A texture that is not found simply means no icon; the tooltip is still drawn.
 */
public final class ItemIcons {

    // Colors vanilla multiplies grayscale textures with in the inventory (taken from the game's colormaps).
    static final int GRASS = 0x7CBD6B;
    static final int FOLIAGE = 0x48B518;
    static final int FOLIAGE_SPRUCE = 0x619961;
    static final int FOLIAGE_BIRCH = 0x80A755;
    static final int LILY_PAD = 0x208030;
    static final int LEATHER = 0xA06540;
    static final int WATER_BOTTLE = 0x385DC6;

    private static final String[] WOOD = {"oak", "spruce", "birch", "jungle", "acacia", "big_oak"};
    private static final String[] COLOR_BY_BLOCK_META = {"white", "orange", "magenta", "light_blue", "yellow", "lime",
        "pink", "gray", "silver", "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final String[] COLOR_BY_DYE_META = {"black", "red", "green", "brown", "blue", "purple", "cyan",
        "silver", "gray", "pink", "lime", "yellow", "light_blue", "magenta", "orange", "white"};
    private static final String[] FLOWERS = {"rose", "blue_orchid", "allium", "houstonia", "tulip_red",
        "tulip_orange", "tulip_white", "tulip_pink", "oxeye_daisy"};
    private static final String[] SLAB_TOP = {"stone_slab_top", "sandstone_top", "planks_oak", "cobblestone", "brick",
        "stonebrick", "nether_brick", "quartz_block_top"};
    private static final String[] SLAB_SIDE = {"stone_slab_side", "sandstone_normal", "planks_oak", "cobblestone",
        "brick", "stonebrick", "nether_brick", "quartz_block_side"};
    /** Block types that are drawn as a flat picture in an inventory instead of as a cube. */
    private static final Set<Integer> FLAT_RENDER_TYPES = new LinkedHashSet<Integer>(Arrays.asList(
        1, 2, 5, 6, 8, 9, 12, 18, 19, 20, 23, 28, 29, 30, 40, 41));

    private static final Field ITEM_ICON_NAME = field(Item.class, "iconString", "field_111218_cA");
    private static final Field BLOCK_TEXTURE_NAME = field(Block.class, "textureName", "field_149768_d");

    private ItemIcons() {
    }

    private static <E> Field field(Class<E> owner, String mcpName, String srgName) {
        try {
            return ReflectionHelper.<E>findField(owner, mcpName, srgName);
        } catch (RuntimeException e) {
            return null; // reflection blocked: modded items then simply have no icon
        }
    }

    // ------------------------------------------------------------------ entry point

    /** Where a modded item whose picture cannot be worked out from its own code is mentioned. */
    public static void useLogger(PlatformLogger logger) {
        IconReplay.useLogger(logger);
    }

    /**
     * @param modIcons whether a modded item's own icon code may be run (see {@link IconReplay}); when not, its
     *                 texture is guessed from its names
     */
    public static IconSpec resolve(ItemStack stack, boolean modIcons) {
        Item item = stack.getItem();
        Object registryName = Item.itemRegistry.getNameForObject(item);
        if (registryName == null) {
            return IconSpec.none();
        }
        String registry = registryName.toString();
        IconSpec icon;
        try {
            icon = resolve(stack, item, registry, modIcons, true);
        } catch (RuntimeException | LinkageError e) {
            icon = IconSpec.none();
        }
        if (ModNames.namespace(registry).equals("minecraft")) {
            return icon;
        }
        // The names with the stack's data in them come first; the one without is of a plainer stack.
        Layer sprite = InventoryIconPaths.fallback(registry, stack);
        IconSpec withSprite = icon.withFallback(sprite, stack.hasTagCompound() ? sprite.candidates().size() - 1 : 1);
        // What the names of a machine block lead to is a stand-in; the client's own picture is the right one. So is
        // it for a lootbag, whose group pictures a modpack hands to its clients and a server may not have.
        return GregTechBlockIcons.isMachine(Block.getBlockFromItem(item)) || LootBagIcons.is(registry)
            ? withSprite.preferringFallback() : withSprite;
    }

    /**
     * The faces of a block item as its block gives them (top, south, east), for drawing something else with them: a
     * microblock or a fence made of the block. A block that is not a cube is not put into its shape either.
     */
    static IconSpec faces(ItemStack stack, boolean modIcons) {
        Item item = stack.getItem();
        Object registryName = Item.itemRegistry.getNameForObject(item);
        if (registryName == null) {
            return IconSpec.none();
        }
        try {
            return resolve(stack, item, registryName.toString(), modIcons, false);
        } catch (RuntimeException | LinkageError e) {
            return IconSpec.none();
        }
    }

    /** @param inventory whether a block is wanted as its own item shows it, or as its bare faces */
    private static IconSpec resolve(ItemStack stack, Item item, String registry, boolean modIcons, boolean inventory) {
        int meta = stack.getItemDamage();
        if (LootBagIcons.is(registry)) {
            return LootBagIcons.resolve(meta);
        }
        if (BuildCraftFacadeIcons.is(registry)) {
            IconSpec facade = BuildCraftFacadeIcons.resolve(stack, modIcons);
            if (facade != null) {
                return facade;
            }
        }
        if (Ae2FacadeIcons.is(registry)) {
            IconSpec facade = Ae2FacadeIcons.resolve(stack, modIcons);
            if (facade != null) {
                return facade;
            }
        }
        if (ExtraUtilitiesMicroblockIcons.is(registry)) {
            IconSpec micro = ExtraUtilitiesMicroblockIcons.resolve(stack, modIcons);
            if (micro != null) {
                return micro;
            }
        }
        if (registry.equals("ForgeMicroblock:microblock")) {
            IconSpec micro = ExtraUtilitiesMicroblockIcons.resolveForgePart(stack, modIcons);
            if (micro != null) {
                return micro;
            }
        }
        if (EnderStorageIcons.is(registry)) {
            IconSpec ender = EnderStorageIcons.resolve(registry, stack);
            if (ender != null) {
                return ender;
            }
        }
        Block block = Block.getBlockFromItem(item);
        if (modIcons && registry.startsWith("StevesCarts:")) {
            IconSpec cart = StevesCartsIcons.resolve(registry, stack, textures(item.getClass(), registry));
            if (cart != null) {
                return cart;
            }
        }
        if (block != null && block != Blocks.air) {
            List<ModTextures.Root> roots = textures(block.getClass(), registry);
            IconSpec faces = ColoredBlockIcons.paint(block, meta,
                block(block, stack, registry, meta, roots, modIcons));
            if (!inventory) {
                return faces;
            }
            boolean turned = InventoryView.turned(block, registry);
            IconSpec shaped = BlockShapes.apply(block, turned ? InventoryView.of(faces) : faces, turned);
            return modIcons ? ChiselIcons.item(block, registry, meta, shaped, roots) : shaped;
        }
        return item(item, stack, registry, meta, textures(item.getClass(), registry), modIcons);
    }

    // ------------------------------------------------------------------ items

    private static IconSpec item(Item item, ItemStack stack, String registry, int meta,
                                 List<ModTextures.Root> textures, boolean modIcons) {
        boolean vanilla = ModNames.namespace(registry).equals("minecraft");
        String name = ModNames.path(registry);
        if (vanilla) {
            switch (name) {
                case "dye":
                    return sprite(i("dye_powder_" + at(COLOR_BY_DYE_META, meta)));
                case "coal":
                    return sprite(i(meta == 1 ? "charcoal" : "coal"));
                case "fish":
                    return sprite(i(at(new String[] {"fish_cod_raw", "fish_salmon_raw", "fish_clownfish_raw",
                        "fish_pufferfish_raw"}, meta)));
                case "cooked_fished":
                    return sprite(i(at(new String[] {"fish_cod_cooked", "fish_salmon_cooked"}, meta)));
                case "skull":
                    return sprite(i(at(new String[] {"skull_skeleton", "skull_wither", "skull_zombie", "skull_steve",
                        "skull_creeper"}, meta)));
                case "bow":
                    return sprite(i("bow_standby"));
                case "fishing_rod":
                    return sprite(i("fishing_rod_uncast"));
                case "map":
                    return sprite(i("map_empty"));
                case "filled_map":
                    return sprite(i("map_filled"));
                case "potion":
                    return potion(item, stack, meta);
                case "spawn_egg":
                    return spawnEgg(meta);
                default:
                    break;
            }
        }
        if (item instanceof ItemArmor && ((ItemArmor) item).getArmorMaterial() == ItemArmor.ArmorMaterial.CLOTH) {
            String icon = iconName(item);
            return leather(stack, icon != null ? icon : name);
        }
        String unlocalized = item.getUnlocalizedName();
        String variant = vanilla ? null : variantName(stack, unlocalized);
        Layer guess = Layer.of(itemCandidates(registry, iconName(item), unlocalized, variant, textures));
        if (!vanilla && modIcons) {
            IconSpec tool = TinkersIcons.resolve(item, stack, textures);
            if (tool != null) {
                return tool;
            }
            tool = GregTechIcons.tool(item, stack, textures);
            if (tool != null) {
                return withGuesses(tool, sprite(guess));
            }
            IconSpec replayed = IconReplay.item(item, stack, ModTextures.homes(ModNames.namespace(registry)), textures);
            if (replayed != null) {
                return withGuesses(replayed, sprite(guess));
            }
        }
        return sprite(guess);
    }

    private static IconSpec potion(Item item, ItemStack stack, int meta) {
        int color = WATER_BOTTLE;
        List<?> effects = item instanceof ItemPotion ? ((ItemPotion) item).getEffects(stack) : null;
        if (effects != null && !effects.isEmpty()) {
            color = PotionHelper.calcPotionLiquidColor(effects);
        }
        String bottle = ItemPotion.isSplash(meta) ? "potion_bottle_splash" : "potion_bottle_drinkable";
        return IconSpec.sprite(Layer.tinted(color, "minecraft:items/potion_overlay"), Layer.of("minecraft:items/" + bottle));
    }

    private static IconSpec spawnEgg(int meta) {
        Object info = EntityList.entityEggs.get(Integer.valueOf(meta));
        if (!(info instanceof EntityList.EntityEggInfo)) {
            return IconSpec.sprite(Layer.of("minecraft:items/spawn_egg"), Layer.of("minecraft:items/spawn_egg_overlay"));
        }
        EntityList.EntityEggInfo egg = (EntityList.EntityEggInfo) info;
        return IconSpec.sprite(Layer.tinted(egg.primaryColor, "minecraft:items/spawn_egg"),
            Layer.tinted(egg.secondaryColor, "minecraft:items/spawn_egg_overlay"));
    }

    /** Dyeable armor: the base picture tinted with the dye color, and an untinted overlay on top. */
    private static IconSpec leather(ItemStack stack, String iconName) {
        int color = LEATHER;
        if (stack.hasTagCompound() && stack.getTagCompound().hasKey("display", 10)) {
            NBTTagCompound display = stack.getTagCompound().getCompoundTag("display");
            if (display.hasKey("color", 3)) {
                color = display.getInteger("color");
            }
        }
        String texture = qualify("items", iconName, "minecraft");
        return IconSpec.sprite(Layer.tinted(color, texture), Layer.of(texture + "_overlay"));
    }

    // ------------------------------------------------------------------ blocks

    static IconSpec block(Block block, ItemStack stack, String registry, int meta, List<ModTextures.Root> textures,
                          boolean modIcons) {
        if (ModNames.namespace(registry).equals("minecraft")) {
            IconSpec known = vanillaBlock(ModNames.path(registry), meta);
            if (known != null) {
                return known;
            }
        }
        if (modIcons) {
            IconSpec glass = ColoredBlockIcons.connectedGlass(block, meta);
            if (glass != null) {
                return glass;
            }
            IconSpec chiselled = ChiselIcons.block(block, registry, meta, textures);
            if (chiselled != null) {
                return chiselled;
            }
            IconSpec layered = GregTechBlockIcons.block(block, meta, textures);
            if (layered != null) {
                return layered;
            }
            IconSpec wood = ExtraTreesIcons.block(block, stack, registry, textures);
            if (wood != null) {
                return wood;
            }
            IconSpec tank = RailcraftIcons.tank(block, registry, meta, textures);
            if (tank != null) {
                return tank;
            }
            IconSpec cut = RailcraftIcons.sheet(registry, meta, textures);
            if (cut != null) {
                return cut;
            }
            if (registry.equals("ProjRed|Illumination:projectred.illumination.lamp") && meta >= 0 && meta < 32) {
                Layer lamp = Layer.of("projectred:blocks/lighting/lamp" + (meta < 16 ? "off/" : "on/") + (meta & 15));
                return IconSpec.cube(lamp, lamp, lamp);
            }
        }
        String texture = textureName(block);
        String unlocalized = block.getUnlocalizedName();
        List<String> raws = rawBlockNames(registry, texture, unlocalized);
        List<String> variants = ModNames.namespace(registry).equals("minecraft") ? Collections.<String>emptyList()
            : variantPaths(registry, variantName(stack, unlocalized));
        List<String> bases = blockBases(registry, raws);
        boolean flat = FLAT_RENDER_TYPES.contains(block.getRenderType());
        IconSpec guess;
        if (flat) {
            guess = sprite(Layer.of(withSuffix(bases, textures, registry, raws, "")));
        } else {
            // Top, south (where machines have their front) and east; InventoryView turns them for the inventory.
            guess = IconSpec.cube(
                Collections.singletonList(Layer.of(withSuffix(bases, textures, registry, raws, "_top", ""))),
                Collections.singletonList(Layer.of(withSuffix(bases, textures, registry, raws, "_front", "_front_off",
                    "_face_off", "_side", ""))),
                Collections.singletonList(Layer.of(withSuffix(bases, textures, registry, raws, "_side", ""))),
                1.0);
        }
        IconSpec variant = knownBlockVariant(variants, textures, registry, flat);
        if (variant != null) {
            guess = withGuesses(variant, guess);
        }
        IconSpec replayed = !modIcons || ModNames.namespace(registry).equals("minecraft") && !(block instanceof net.minecraft.block.BlockStairs) ? null
            : IconReplay.block(block, meta, !flat, ModTextures.homes(ModNames.namespace(registry)), textures);
        return replayed == null ? guess : withGuesses(replayed, guess);
    }

    /** Vanilla blocks that do not follow the plain "one texture named after the block" rule; null for the others. */
    static IconSpec vanillaBlock(String name, int meta) {
        switch (name) {
            // metadata 0, the block as an item, shows pores on every side
            case "red_mushroom_block":
                return all(meta == 0 ? "mushroom_block_inside" : "mushroom_block_skin_red", 1.0);
            case "brown_mushroom_block":
                return all(meta == 0 ? "mushroom_block_inside" : "mushroom_block_skin_brown", 1.0);
            case "stone_button":
                return all("stone", 0.25);
            case "wooden_button":
                return all("planks_oak", 0.25);
            case "hopper":
                return sprite(i("hopper"));
            case "grass":
                return cube(face(bt(GRASS, "grass_top")), face(b("grass_side"), bt(GRASS, "grass_side_overlay")),
                    face(b("grass_side"), bt(GRASS, "grass_side_overlay")), 1.0);
            case "dirt":
                return meta == 2 ? cube(face(b("dirt_podzol_top")), face(b("dirt_podzol_side")),
                    face(b("dirt_podzol_side")), 1.0) : all("dirt", 1.0);
            case "planks":
                return all("planks_" + at(WOOD, meta), 1.0);
            case "log":
            case "log2": {
                String wood = at(WOOD, (name.equals("log2") ? 4 : 0) + (meta & 3));
                return cube(face(b("log_" + wood + "_top")), face(b("log_" + wood)), face(b("log_" + wood)), 1.0);
            }
            case "leaves":
            case "leaves2": {
                String wood = at(WOOD, (name.equals("leaves2") ? 4 : 0) + (meta & 3));
                int tint = wood.equals("spruce") ? FOLIAGE_SPRUCE : (wood.equals("birch") ? FOLIAGE_BIRCH : FOLIAGE);
                return cube(face(bt(tint, "leaves_" + wood)), face(bt(tint, "leaves_" + wood)),
                    face(bt(tint, "leaves_" + wood)), 1.0);
            }
            case "sapling":
                return sprite(b("sapling_" + at(new String[] {"oak", "spruce", "birch", "jungle", "acacia", "roofed_oak"},
                    meta & 7)));
            case "sand":
                return all(meta == 1 ? "red_sand" : "sand", 1.0);
            case "sandstone": {
                String side = at(new String[] {"sandstone_normal", "sandstone_carved", "sandstone_smooth"}, meta);
                return cube(face(b("sandstone_top")), face(b(side)), face(b(side)), 1.0);
            }
            case "tallgrass":
                return sprite(bt(GRASS, meta == 2 ? "fern" : "tallgrass"));
            case "vine":
                return sprite(bt(FOLIAGE, "vine"));
            case "waterlily":
                return sprite(bt(LILY_PAD, "waterlily"));
            case "wool":
                return all("wool_colored_" + at(COLOR_BY_BLOCK_META, meta), 1.0);
            case "carpet":
                return all("wool_colored_" + at(COLOR_BY_BLOCK_META, meta), 0.0625);
            case "stained_hardened_clay":
                return all("hardened_clay_stained_" + at(COLOR_BY_BLOCK_META, meta), 1.0);
            case "stained_glass":
                return all("glass_" + at(COLOR_BY_BLOCK_META, meta), 1.0);
            case "stained_glass_pane":
                return sprite(b("glass_" + at(COLOR_BY_BLOCK_META, meta)));
            case "glass_pane":
                return sprite(b("glass"));
            case "yellow_flower":
                return sprite(b("flower_dandelion"));
            case "red_flower":
                return sprite(b("flower_" + at(FLOWERS, meta)));
            case "double_plant": {
                String[] tops = {"double_plant_sunflower_front", "double_plant_syringa_top", "double_plant_grass_top",
                    "double_plant_fern_top", "double_plant_rose_top", "double_plant_paeonia_top"};
                String top = at(tops, meta & 7);
                return sprite((meta & 7) == 2 || (meta & 7) == 3 ? bt(GRASS, top) : b(top));
            }
            case "stonebrick":
                return all(at(new String[] {"stonebrick", "stonebrick_mossy", "stonebrick_cracked",
                    "stonebrick_carved"}, meta), 1.0);
            case "monster_egg":
                return all(at(new String[] {"stone", "cobblestone", "stonebrick", "stonebrick_mossy",
                    "stonebrick_cracked", "stonebrick_carved"}, meta), 1.0);
            case "cobblestone_wall":
                return all(meta == 1 ? "cobblestone_mossy" : "cobblestone", 1.0);
            case "quartz_block": {
                String[][] faces = {{"quartz_block_top", "quartz_block_side"},
                    {"quartz_block_chiseled_top", "quartz_block_chiseled"}, {"quartz_block_lines_top", "quartz_block_lines"}};
                String[] pair = faces[Math.min(Math.max(meta, 0), 2)];
                return cube(face(b(pair[0])), face(b(pair[1])), face(b(pair[1])), 1.0);
            }
            case "stone_slab":
            case "double_stone_slab": {
                int type = meta & 7;
                return cube(face(b(SLAB_TOP[type])), face(b(SLAB_SIDE[type])), face(b(SLAB_SIDE[type])),
                    name.startsWith("double") ? 1.0 : 0.5);
            }
            case "wooden_slab":
            case "double_wooden_slab":
                return all("planks_" + at(WOOD, meta & 7), name.startsWith("double") ? 1.0 : 0.5);
            // its front is towards the west, which the inventory shows on the left: given here as the east face
            case "crafting_table":
                return cube(face(b("crafting_table_top")), face(b("crafting_table_side")),
                    face(b("crafting_table_front")), 1.0);
            case "furnace":
            case "lit_furnace":
                return cube(face(b("furnace_top")), face(b("furnace_front_off")), face(b("furnace_side")), 1.0);
            case "dispenser":
            case "dropper":
                return cube(face(b("furnace_top")), face(b(name + "_front_horizontal")), face(b("furnace_side")), 1.0);
            case "bookshelf":
                return cube(face(b("planks_oak")), face(b("bookshelf")), face(b("bookshelf")), 1.0);
            case "lit_pumpkin":
                return cube(face(b("pumpkin_top")), face(b("pumpkin_face_on")), face(b("pumpkin_side")), 1.0);
            case "piston":
            case "sticky_piston":
                return cube(face(b(name.equals("piston") ? "piston_top_normal" : "piston_top_sticky")),
                    face(b("piston_side")), face(b("piston_side")), 1.0);
            case "enchanting_table":
                return cube(face(b("enchanting_table_top")), face(b("enchanting_table_side")),
                    face(b("enchanting_table_side")), 0.75);
            case "end_portal_frame":
                return cube(face(b("endframe_top")), face(b("endframe_side")), face(b("endframe_side")), 0.8125);
            case "farmland":
                return cube(face(b("farmland_dry")), face(b("dirt")), face(b("dirt")), 0.9375);
            case "snow_layer":
                return all("snow", 0.125);
            case "trapdoor":
                return all("trapdoor", 0.1875);
            case "wooden_pressure_plate":
                return all("planks_oak", 0.0625);
            case "stone_pressure_plate":
                return all("stone", 0.0625);
            case "light_weighted_pressure_plate":
                return all("gold_block", 0.0625);
            case "heavy_weighted_pressure_plate":
                return all("iron_block", 0.0625);
            case "fence":
            case "fence_gate":
                return all("planks_oak", 1.0);
            case "nether_brick_fence":
                return all("nether_brick", 1.0);
            // Stairs are drawn as the block they are made of.
            case "oak_stairs":
                return all("planks_oak", 1.0);
            case "spruce_stairs":
                return all("planks_spruce", 1.0);
            case "birch_stairs":
                return all("planks_birch", 1.0);
            case "jungle_stairs":
                return all("planks_jungle", 1.0);
            case "acacia_stairs":
                return all("planks_acacia", 1.0);
            case "dark_oak_stairs":
                return all("planks_big_oak", 1.0);
            case "stone_stairs":
                return all("cobblestone", 1.0);
            case "brick_stairs":
                return all("brick", 1.0);
            case "stone_brick_stairs":
                return all("stonebrick", 1.0);
            case "nether_brick_stairs":
                return all("nether_brick", 1.0);
            case "sandstone_stairs":
                return cube(face(b("sandstone_top")), face(b("sandstone_normal")), face(b("sandstone_normal")), 1.0);
            case "quartz_stairs":
                return cube(face(b("quartz_block_top")), face(b("quartz_block_side")), face(b("quartz_block_side")),
                    1.0);
            // Drawn by the game's entity renderer, from the sheet of its model.
            case "chest":
                return IconSpec.model(ChestModel.boxes("minecraft:entity/chest/normal", 0));
            case "trapped_chest":
                return IconSpec.model(ChestModel.boxes("minecraft:entity/chest/trapped", 0));
            case "ender_chest":
                return IconSpec.model(ChestModel.boxes("minecraft:entity/chest/ender", 0));
            case "anvil":
                return AnvilModel.of(meta);
            // The bed is an item with a flat picture of its own; its block has none.
            case "bed":
                return IconSpec.none();
            default:
                return null;
        }
    }

    // ------------------------------------------------------------------ replay plus guesses

    /**
     * The replayed picture with the guessed texture names behind each of its single layers, so that a name the replay
     * got but no file has still falls back to what the registry name suggests.
     */
    private static IconSpec withGuesses(IconSpec replayed, IconSpec guess) {
        if (replayed.kind() != guess.kind()) {
            return replayed;
        }
        List<List<Layer>> replayedFaces = replayed.faces();
        List<List<Layer>> guessFaces = guess.faces();
        List<List<Layer>> merged = new ArrayList<List<Layer>>();
        for (int i = 0; i < replayedFaces.size(); i++) {
            List<Layer> layers = replayedFaces.get(i);
            if (layers.size() == 1 && guessFaces.get(i).size() == 1) {
                Layer base = layers.get(0);
                Set<String> names = new LinkedHashSet<String>(base.candidates());
                names.addAll(guessFaces.get(i).get(0).candidates());
                String[] all = names.toArray(new String[0]);
                layers = Collections.singletonList(base.tint() < 0 ? Layer.of(all) : Layer.tinted(base.tint(), all));
            }
            merged.add(layers);
        }
        if (replayed.kind() == IconSpec.Kind.SPRITE) {
            return IconSpec.sprite(merged.get(0).toArray(new Layer[0]));
        }
        return IconSpec.cube(merged.get(0), merged.get(1), merged.get(2), guess.cubeHeight());
    }

    // ------------------------------------------------------------------ naming helpers

    static String iconName(Item item) {
        return readString(ITEM_ICON_NAME, item);
    }

    static String textureName(Block block) {
        return readString(BLOCK_TEXTURE_NAME, block);
    }

    private static String readString(Field field, Object owner) {
        if (field == null) {
            return null;
        }
        try {
            Object value = field.get(owner);
            return value instanceof String && !((String) value).isEmpty() ? (String) value : null;
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    /**
     * The textures a modded thing's own files hold: where the class came from, and the mod's container. Empty for
     * vanilla, whose names are known.
     */
    static List<ModTextures.Root> textures(Class<?> type, String registry) {
        String namespace = ModNames.namespace(registry);
        if (namespace.equals("minecraft")) {
            return Collections.emptyList();
        }
        Set<File> sources = new LinkedHashSet<File>();
        String name = type.getName();
        if (!name.startsWith("net.minecraft.") && !name.startsWith("net.minecraftforge.") && !name.startsWith("cpw.mods.")) {
            sources.add(codeSource(type)); // an item built from a vanilla class says nothing about the mod
        }
        try {
            ModContainer mod = Loader.instance().getIndexedModList().get(namespace);
            if (mod != null) {
                sources.add(mod.getSource());
            }
        } catch (RuntimeException ignored) {
            // the mod list is not ready; the class's own jar is all there is
        }
        List<ModTextures.Root> roots = new ArrayList<ModTextures.Root>();
        for (File source : sources) {
            ModTextures.Root root = ModTextures.of(source);
            if (!root.isEmpty()) {
                roots.add(root);
            }
        }
        return roots;
    }

    private static File codeSource(Class<?> type) {
        try {
            CodeSource code = type.getProtectionDomain().getCodeSource();
            URL url = code == null ? null : code.getLocation();
            return url == null ? null : new File(url.toURI());
        } catch (java.net.URISyntaxException | RuntimeException e) {
            return null;
        }
    }

    private static final String[] STATE_SUFFIXES = {"_standby", "_uncast", "_00", "_empty", "_generic"};

    /** Texture names to try for an item, best first: what its own files confirm, then what it was built with. */
    static String[] itemCandidates(String registry, String iconString, String unlocalized, String variant,
                                   List<ModTextures.Root> textures) {
        String domain = ModNames.namespace(registry);
        List<String> homes = ModTextures.homes(domain);
        List<String> names = new ArrayList<String>();
        names.add(iconString);
        names.add(ModNames.path(registry));
        names.add(stripPrefix(unlocalized, "item."));
        Set<String> out = new LinkedHashSet<String>();
        List<String> variants = variantPaths(registry, variant);
        for (String path : variants) {
            for (ModTextures.Root root : textures) {
                out.addAll(root.find("items", path, homes));
            }
        }
        if (out.isEmpty()) {
            for (String path : variants) {
                for (ModTextures.Root root : textures) {
                    out.addAll(root.find("blocks", path, homes));
                }
            }
        }
        boolean first = true;
        for (String raw : names) { // what the mod's own files really contain
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            for (ModTextures.Root root : textures) {
                out.addAll(root.find("items", raw, homes));
                if (first) {
                    for (String suffix : STATE_SUFFIXES) {
                        out.addAll(root.find("items", raw + suffix, homes));
                    }
                }
            }
            first = false;
        }
        first = true;
        for (String raw : names) { // and the guesses, for textures that are not in a mod we can look inside
            if (raw == null || raw.isEmpty()) {
                continue;
            }
            String qualified = qualify("items", raw, "minecraft");
            out.add(qualified);
            if (raw.indexOf(':') < 0) {
                for (String home : homes) {
                    out.add(qualify("items", raw, home));
                }
            }
            if (first) { // items with several states keep the idle picture under a suffix
                for (String suffix : STATE_SUFFIXES) {
                    out.add(qualified + suffix);
                }
                first = false;
            }
        }
        return out.toArray(new String[0]);
    }

    private static String variantName(ItemStack stack, String unlocalized) {
        try {
            String variant = stack.getUnlocalizedName();
            return variant == null || variant.equals(unlocalized) ? null : variant;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** Translation keys for subtypes commonly include the actual asset name after the mod or registry prefix. */
    private static List<String> variantPaths(String registry, String variant) {
        if (variant == null || variant.isEmpty()) {
            return Collections.emptyList();
        }
        String path = stripPrefix(stripPrefix(variant, "item."), "tile.");
        String namespace = ModNames.namespace(registry);
        if (path.regionMatches(true, 0, namespace + ".", 0, namespace.length() + 1)
            || path.regionMatches(true, 0, namespace + ":", 0, namespace.length() + 1)) {
            path = path.substring(namespace.length() + 1);
        }
        List<String> paths = new ArrayList<String>();
        paths.add(path);
        String group = stripPrefix(stripPrefix(ModNames.path(registry), "item."), "tile.");
        if (path.startsWith(group + ".")) {
            String subtype = path.substring(group.length() + 1);
            paths.add(group + "/" + subtype);
            paths.add(subtype);
        }
        return paths;
    }

    private static IconSpec knownBlockVariant(List<String> paths, List<ModTextures.Root> textures, String registry,
                                              boolean flat) {
        List<String> homes = ModTextures.homes(ModNames.namespace(registry));
        for (String path : paths) {
            for (ModTextures.Root root : textures) {
                List<String> matches = root.find("blocks", path, homes);
                if (!matches.isEmpty()) {
                    Layer layer = Layer.of(matches.toArray(new String[0]));
                    return flat ? sprite(layer) : IconSpec.cube(layer, layer, layer);
                }
            }
        }
        return null;
    }

    /** The names a block's textures start with, best first (before a texture domain is added). */
    private static List<String> rawBlockNames(String registry, String textureName, String unlocalized) {
        List<String> raws = new ArrayList<String>();
        for (String raw : new String[] {textureName, ModNames.path(registry), stripPrefix(unlocalized, "tile.")}) {
            if (raw != null && !raw.isEmpty() && !raws.contains(raw)) {
                raws.add(raw);
            }
        }
        return raws;
    }

    private static List<String> blockBases(String registry, List<String> raws) {
        List<String> homes = ModTextures.homes(ModNames.namespace(registry));
        Set<String> out = new LinkedHashSet<String>();
        for (String raw : raws) {
            out.add(qualify("blocks", raw, "minecraft"));
            if (raw.indexOf(':') < 0) {
                for (String home : homes) {
                    out.add(qualify("blocks", raw, home));
                }
            }
        }
        return new ArrayList<String>(out);
    }

    /**
     * Every name with every suffix, grouped so that a more specific suffix wins over a plain name; for each suffix
     * the textures the mod's own files confirm come before the guesses.
     */
    private static String[] withSuffix(List<String> bases, List<ModTextures.Root> textures, String registry,
                                       List<String> raws, String... suffixes) {
        List<String> homes = ModTextures.homes(ModNames.namespace(registry));
        Set<String> out = new LinkedHashSet<String>();
        for (String suffix : suffixes) {
            for (String raw : raws) {
                for (ModTextures.Root root : textures) {
                    out.addAll(root.find("blocks", raw + suffix, homes));
                }
            }
            for (String base : bases) {
                out.add(base + suffix);
            }
        }
        return out.toArray(new String[0]);
    }

    /** {@code name} to {@code domain:folder/name}; a name that already has a domain keeps it. */
    static String qualify(String folder, String name, String defaultDomain) {
        int colon = name.indexOf(':');
        return colon < 0 ? defaultDomain + ":" + folder + "/" + name
            : name.substring(0, colon) + ":" + folder + "/" + name.substring(colon + 1);
    }

    private static String stripPrefix(String value, String prefix) {
        if (value == null) {
            return null;
        }
        return value.startsWith(prefix) ? value.substring(prefix.length()) : value;
    }

    private static String at(String[] names, int index) {
        return names[Math.max(0, Math.min(names.length - 1, index))];
    }

    // ------------------------------------------------------------------ tiny builders for the vanilla tables

    private static Layer b(String name) {
        return Layer.of("minecraft:blocks/" + name);
    }

    private static Layer bt(int tint, String name) {
        return Layer.tinted(tint, "minecraft:blocks/" + name);
    }

    private static Layer i(String name) {
        return Layer.of("minecraft:items/" + name);
    }

    private static List<Layer> face(Layer... layers) {
        return Arrays.asList(layers);
    }

    private static IconSpec sprite(Layer layer) {
        return IconSpec.sprite(layer);
    }

    private static IconSpec cube(List<Layer> top, List<Layer> left, List<Layer> right, double height) {
        return IconSpec.cube(top, left, right, height);
    }

    /** A block with the same texture on every side. */
    private static IconSpec all(String texture, double height) {
        return IconSpec.cube(face(b(texture)), face(b(texture)), face(b(texture)), height);
    }
}
