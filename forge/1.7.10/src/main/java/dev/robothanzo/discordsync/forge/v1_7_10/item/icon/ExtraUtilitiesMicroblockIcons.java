package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLeaves;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import java.lang.reflect.Method;
import java.util.function.Predicate;

/**
 * ExtraUtilities' microblocks (the pipe jacket, fence, wall and sphere cut from some other block) drawn from that block's
 * own faces, instead of from a captured picture per material. The shape is the item's damage value
 * ({@link MicroblockModels}); the material is the {@code mat} string of its NBT, ForgeMultipart's material key: the
 * registry name of the block plus {@code _<meta>} for a meta above 0.
 *
 * <p>There is no compile-time link to ForgeMultipart. The key is first parsed against the block registry
 * ({@link #parseKey}); a material the registry does not explain (the old style keys such as {@code tile.cloth}, which are
 * unlocalised names, or a mod's own material class) is asked of {@code codechicken.microblock.MicroMaterialRegistry} by
 * reflection when that mod is there, and the material's class tells the few special treatments: grass and mycelium (their
 * sides are pinned to the top of the cuboid), and ExtraUtilities' coloured blocks (a colour of their own). Whatever cannot
 * be worked out gives {@code null}, so that the caller keeps the captured picture as the fallback, and the model itself
 * gives way to the captured picture when the pack has one.
 */
final class ExtraUtilitiesMicroblockIcons {

    static final String REGISTRY = "ExtraUtilities:microblocks";

    /** The colour of the vanilla foliage colour map at (0.5, 1.0), which a microblock of leaves is multiplied with. */
    static final int LEAVES_COLOUR = 0x5BAB46;

    private ExtraUtilitiesMicroblockIcons() {
    }

    static boolean is(String registry) {
        return REGISTRY.equals(registry);
    }

    // ------------------------------------------------------------------ the key

    /** A block, by registry name, and the meta of the material. */
    static final class Key {
        final String block;
        final int meta;

        Key(String block, int meta) {
            this.block = block;
            this.meta = meta;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key && ((Key) o).block.equals(block) && ((Key) o).meta == meta;
        }

        @Override
        public int hashCode() {
            return block.hashCode() * 31 + meta;
        }

        @Override
        public String toString() {
            return block + "#" + meta;
        }
    }

    /**
     * The biggest meta a key can carry: the suffix is the item damage of the material's stack, not only the 4 bits of a
     * placed block (ExtraTrees' planks and logs, Forestry's, BartWorks' werkstoff blocks and ProjectRed's lamps have
     * suffixes up to 96), and a damage value is a short.
     */
    private static final int MAX_META = Short.MAX_VALUE;

    /**
     * ForgeMultipart's {@code BlockMicroMaterial.materialKey(block, meta)} the other way round: the registry name of the
     * block, plus {@code _<meta>} for a meta above 0. The whole key is tried as a block name first (a block called
     * {@code thing_2} is that block at meta 0, and a name such as {@code gt.blockcasings2} or {@code werkstoffblocks.01}
     * keeps the digits it ends in). Otherwise the key is split at its last underscore, the part after it being the meta
     * (digits only, no leading zero, 1 to 32767: that is what the key writes) and the part before it having to be a
     * registered block; since only the last underscore can have digits after it, that is the longest prefix there is.
     * A key that names no block (the old style {@code tile.*} unlocalised names, {@code forgemicroblock:missing}) gives
     * {@code null}.
     *
     * <p>When the whole key and the split are both registered blocks ({@code thing_2} against {@code thing} at meta 2),
     * the whole key wins. In the 4,853 keys of the capture none is ambiguous.
     *
     * @param exists whether a block of that registry name exists
     */
    static Key parseKey(String key, Predicate<String> exists) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        if (exists.test(key)) {
            return new Key(key, 0);
        }
        int underscore = key.lastIndexOf('_');
        if (underscore <= 0 || underscore == key.length() - 1) {
            return null;
        }
        int meta = meta(key, underscore + 1);
        if (meta < 1) {
            return null;
        }
        String name = key.substring(0, underscore);
        return exists.test(name) ? new Key(name, meta) : null;
    }

    /** The canonical decimal number from {@code from} to the end of the key (no sign, no leading zero), or -1. */
    private static int meta(String key, int from) {
        int digits = key.length() - from;
        if (digits < 1 || digits > 5 || key.charAt(from) == '0') {
            return -1;
        }
        int meta = 0;
        for (int i = from; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            meta = meta * 10 + (c - '0');
        }
        return meta <= MAX_META ? meta : -1;
    }

    // ------------------------------------------------------------------ the material

    /** A material as worked out: the block and meta, and how it treats the faces. */
    static final class Material {
        final Block block;
        final int meta;
        final MicroblockModels.Variant variant;
        /** The colour of the material itself, or -1 when it has none of its own. */
        final int colour;

        Material(Block block, int meta, MicroblockModels.Variant variant, int colour) {
            this.block = block;
            this.meta = meta;
            this.variant = variant;
            this.colour = colour;
        }
    }

    /**
     * The picture of a microblock stack: the shape of its damage value cut from the faces of its material, or
     * {@code null} when the shape, the material or the material's block icon is not known.
     */
    static IconSpec resolve(ItemStack stack, boolean modIcons) {
        int shape = stack.getItemDamage();
        if (!MicroblockModels.isShape(shape)) {
            return null;
        }
        MicroblockModels.Host host = host(stack, modIcons);
        return host == null ? null : captured(MicroblockModels.model(shape, host));
    }

    /** ForgeMultipart's own microblocks name their material the same way. */
    static IconSpec resolveForgePart(ItemStack stack, boolean modIcons) {
        if (!MicroblockModels.isForgePart(stack.getItemDamage())) {
            return null;
        }
        MicroblockModels.Host host = host(stack, modIcons);
        return host == null ? null : captured(MicroblockModels.forgePart(stack.getItemDamage(), host));
    }

    /** The faces of the material in a microblock stack's NBT, or {@code null} when they are not known. */
    private static MicroblockModels.Host host(ItemStack stack, boolean modIcons) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey("mat", 8)) {
            return null;
        }
        Material material = material(tag.getString("mat"));
        if (material == null || Item.getItemFromBlock(material.block) == null) {
            return null;
        }
        IconSpec icon = ItemIcons.faces(new ItemStack(material.block, 1, material.meta), modIcons);
        return host(icon, material.variant, material.colour, material.block instanceof BlockLeaves);
    }

    private static MicroblockModels.Host host(IconSpec blockIcon, MicroblockModels.Variant variant, int colour,
                                              boolean foliage) {
        MicroblockModels.Host host = MicroblockModels.Host.of(blockIcon, variant);
        if (host == null) {
            return null;
        }
        if (colour >= 0) {
            return host.recoloured(colour);
        }
        // a microblock is multiplied with getBlockColor() of its block, not with the colour of its item
        return foliage ? host.withBlockColour(LEAVES_COLOUR) : host;
    }

    /**
     * The shape drawn with the faces of a material's block icon, or {@code null} when that icon has no faces to take.
     * The captured picture of the pack, when there is one, wins over it ({@link IconSpec#preferringFallback()}).
     *
     * @param colour  the colour of a material that has one of its own, or -1
     * @param foliage whether the block is leaves, which a microblock multiplies with the colour map and not with the colour
     *                of its item
     */
    static IconSpec draw(int shape, IconSpec blockIcon, MicroblockModels.Variant variant, int colour, boolean foliage) {
        MicroblockModels.Host host = host(blockIcon, variant, colour, foliage);
        return host == null ? null : captured(MicroblockModels.model(shape, host));
    }

    /**
     * The captured picture of a microblock, where the pack has one, is what the previous release drew and stays exactly
     * that; the model is for the pack that has none (the facades do the same).
     */
    private static IconSpec captured(IconSpec model) {
        return model == null ? null : model.preferringFallback();
    }

    private static Material material(String key) {
        Material viaMod = forgeMultipartMaterial(key);
        if (viaMod != null) {
            return viaMod;
        }
        Key parsed = parseKey(key, ExtraUtilitiesMicroblockIcons::blockExists);
        if (parsed == null) {
            return null;
        }
        Block block = (Block) Block.blockRegistry.getObject(parsed.block);
        return new Material(block, parsed.meta, variantOf(block, parsed.meta), -1);
    }

    private static boolean blockExists(String name) {
        return Block.blockRegistry.containsKey(name);
    }

    private static MicroblockModels.Variant variantOf(Block block, int meta) {
        if (block == Blocks.grass && meta == 0) {
            return MicroblockModels.Variant.GRASS;
        }
        if (block == Blocks.mycelium && meta == 0) {
            return MicroblockModels.Variant.PINNED_SIDES;
        }
        return MicroblockModels.Variant.PLAIN;
    }

    // ------------------------------------------------------------------ ForgeMultipart, by reflection

    private static final class Registry {
        static final Method GET_MATERIAL = lookup();

        private static Method lookup() {
            try {
                return Class.forName("codechicken.microblock.MicroMaterialRegistry").getMethod("getMaterial", String.class);
            } catch (Exception | LinkageError e) {
                return null;
            }
        }
    }

    /**
     * What ForgeMultipart says a material key is, or {@code null} when it is not installed, does not know the key, or
     * anything about it is not as expected.
     */
    static Material forgeMultipartMaterial(String key) {
        Method getMaterial = Registry.GET_MATERIAL;
        if (getMaterial == null) {
            return null;
        }
        try {
            Object material = getMaterial.invoke(null, key);
            if (material == null) {
                return null;
            }
            String type = simpleName(material.getClass());
            if (type.startsWith("Missing")) {
                return null;
            }
            Object block = material.getClass().getMethod("block").invoke(material);
            Object meta = material.getClass().getMethod("meta").invoke(material);
            if (!(block instanceof Block) || !(meta instanceof Integer)) {
                return null;
            }
            Block b = (Block) block;
            int m = ((Integer) meta).intValue();
            MicroblockModels.Variant variant = type.startsWith("Grass") ? MicroblockModels.Variant.GRASS
                : type.startsWith("Top") ? MicroblockModels.Variant.PINNED_SIDES : variantOf(b, m);
            int colour = type.startsWith("ColoredBlock") ? extraUtilitiesColour(m) : -1;
            return new Material(b, m, variant, colour);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /** The class name without package and without the {@code $} of a Scala object ({@code getSimpleName} can throw). */
    private static String simpleName(Class<?> type) {
        String name = type.getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        int dollar = name.indexOf('$');
        return dollar > 0 ? name.substring(0, dollar) : name;
    }

    /** {@code BlockColor.initColor[meta]} of ExtraUtilities, as an RGB value, or -1 (none, or all black). */
    private static int extraUtilitiesColour(int meta) {
        try {
            float[][] colours = (float[][]) Class.forName("com.rwtema.extrautils.block.BlockColor")
                .getField("initColor").get(null);
            float[] c = colours[meta & 15];
            int rgb = channel(c[0]) << 16 | channel(c[1]) << 8 | channel(c[2]);
            return rgb == 0 ? -1 : rgb;
        } catch (Exception | LinkageError e) {
            return -1;
        }
    }

    private static int channel(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255f)));
    }
}
