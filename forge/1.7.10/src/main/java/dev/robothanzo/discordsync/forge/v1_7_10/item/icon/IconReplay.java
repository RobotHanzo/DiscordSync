package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.Ghost;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconRegister;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconSlots;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Finds out which textures a modded item or block is drawn with by doing what a client does: the mod's own
 * {@code registerIcons} is run (on a rebuilt copy of its classes, see {@link Ghost}) with a register that records the
 * names it is given, and then the same methods the inventory renderer calls are asked for the icon of each stack, per
 * render pass and with its tint. Unlike guessing file names this is exact for items with sub-types, for blocks that
 * show different pictures per side and meta value, and for multi-layer tinted items.
 *
 * <p>It only works where everything that touches the register is part of the item's or block's own classes. A mod that
 * keeps its textures in a helper of its own (GregTech's icon containers, say) needs its own provider.
 */
final class IconReplay {

    // Method names: the SRG ones are what a mod jar contains on a real server, the others what a development
    // environment contains.
    private static final String[] ITEM_REGISTER = {"func_94581_a", "registerIcons"};
    private static final String[] ITEM_BY_DAMAGE = {"func_77617_a", "getIconFromDamage"};
    private static final String[] ITEM_INDEX = {"func_77650_f", "getIconIndex"};
    private static final String[] ITEM_PASS_BY_DAMAGE = {"func_77618_c", "getIconFromDamageForRenderPass"};
    private static final String[] ITEM_PASS = {"getIcon"};
    private static final String[] ITEM_MULTIPLE = {"func_77623_v", "requiresMultipleRenderPasses"};
    private static final String[] ITEM_PASSES = {"getRenderPasses"};
    private static final String[] ITEM_ATLAS = {"func_94901_k", "getSpriteNumber"};
    private static final String[] ITEM_COLOR = {"func_82790_a", "getColorFromItemStack"};
    private static final String[] BLOCK_REGISTER = {"func_149651_a", "registerBlockIcons"};
    private static final String[] BLOCK_ICON = {"func_149691_a", "getIcon"};
    private static final String[] BLOCK_COLOR = {"func_149741_i", "getRenderColor"};
    private static final int MAX_PASSES = 6;
    /** In the inventory a block shows its top and the faces towards south (left) and east (right). */
    static final int TOP = 1;
    static final int LEFT = 3;
    static final int RIGHT = 5;

    /** The textures names for one picture and its tint. */
    static final class Picture {
        final IconRegister.Named icon;
        final int tint;

        Picture(IconRegister.Named icon, int tint) {
            this.icon = icon;
            this.tint = tint;
        }
    }

    /** One item or block copy that has registered its icons. */
    private static final class Replayed {
        final Ghost ghost;
        final Object copy;
        final boolean block;
        final MethodHandle byDamage;
        final MethodHandle index;
        final MethodHandle pass;
        final MethodHandle passByDamage;
        final MethodHandle multiple;
        final MethodHandle passes;
        final MethodHandle color;
        final MethodHandle blockIcon;
        final MethodHandle blockColor;
        final MethodHandle overlay;

        Replayed(Ghost ghost, Object copy, boolean block) {
            this.overlay = ghost.method(MethodType.methodType(IIcon.class, int.class, int.class), "getOverlayIcon");
            this.ghost = ghost;
            this.copy = copy;
            this.block = block;
            this.byDamage = ghost.method(MethodType.methodType(IIcon.class, int.class), ITEM_BY_DAMAGE);
            this.index = ghost.method(MethodType.methodType(IIcon.class, ItemStack.class), ITEM_INDEX);
            this.pass = ghost.method(MethodType.methodType(IIcon.class, ItemStack.class, int.class), ITEM_PASS);
            this.passByDamage = ghost.method(MethodType.methodType(IIcon.class, int.class, int.class), ITEM_PASS_BY_DAMAGE);
            this.multiple = ghost.method(MethodType.methodType(boolean.class), ITEM_MULTIPLE);
            this.passes = ghost.method(MethodType.methodType(int.class, int.class), ITEM_PASSES);
            this.color = ghost.method(MethodType.methodType(int.class, ItemStack.class, int.class), ITEM_COLOR);
            this.blockIcon = ghost.method(MethodType.methodType(IIcon.class, int.class, int.class), BLOCK_ICON);
            this.blockColor = ghost.method(MethodType.methodType(int.class, int.class), BLOCK_COLOR);
        }
    }

    private static final Map<Object, Optional<Replayed>> CACHE = Collections.synchronizedMap(new IdentityHashMap<Object, Optional<Replayed>>());

    private IconReplay() {
        throw new AssertionError();
    }

    private static volatile PlatformLogger logger;
    private static final Set<Class<?>> REPORTED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void useLogger(PlatformLogger value) {
        logger = value;
    }

    /** Says once per class why a mod's own icon code could not be replayed. */
    private static void report(Object real, String what) {
        PlatformLogger log = logger;
        if (log == null) {
            return;
        }
        String message = "The picture of " + real.getClass().getName() + " could not be worked out from the mod's own "
            + "icon code (" + what + "). DiscordSync will try the available fallback textures.";
        if (REPORTED.add(real.getClass())) {
            log.info(message + " This is mentioned once per class; set items.mod-icons to false to stop trying.");
        } else {
            log.debug(message);
        }
    }

    static {
        GregTechIcons.install();
        IconSlots.setDelegate(new IconSlots.Delegate() {
            @Override
            public IIcon blockIcon(Object block, int side, int meta) {
                return IconReplay.otherBlockIcon(block, side, meta);
            }
        });
    }

    // ------------------------------------------------------------------ items

    /** The flat layers of an item's picture (first is the bottom one), or {@code null} when it cannot be replayed. */
    static IconSpec item(Item item, ItemStack stack, List<String> homes, List<ModTextures.Root> textures) {
        Replayed replayed = replayed(item, false);
        if (replayed == null) {
            return null;
        }
        try {
            List<Picture> pictures = new ArrayList<Picture>();
            int damage = stack.getItemDamage();
            boolean multiple = replayed.multiple != null && (Boolean) replayed.multiple.invokeWithArguments(replayed.copy);
            if (replayed.overlay != null && replayed.blockIcon != null) {
                GregTechIcons.pictures(item, stack, replayed.copy, replayed.blockIcon, replayed.overlay, multiple,
                    replayed.passes, homes, textures, pictures);
            } else if (multiple) {
                int passes = replayed.passes != null ? (Integer) replayed.passes.invokeWithArguments(replayed.copy, damage) : 2;
                for (int p = 0; p < Math.min(passes, MAX_PASSES); p++) {
                    IIcon icon;
                    if (replayed.pass != null) {
                        icon = (IIcon) replayed.pass.invokeWithArguments(replayed.copy, stack, p);
                    } else if (replayed.passByDamage != null) {
                        icon = (IIcon) replayed.passByDamage.invokeWithArguments(replayed.copy, damage, p);
                    } else {
                        icon = single(replayed, stack, damage);
                    }
                    add(pictures, icon, tint(replayed.color, replayed.copy, stack, p));
                }
            } else {
                add(pictures, single(replayed, stack, damage), tint(replayed.color, replayed.copy, stack, 0));
            }
            if (pictures.isEmpty()) {
                report(item, "it registered no picture for this stack");
                return null;
            }
            List<Layer> layers = new ArrayList<Layer>();
            for (Picture picture : pictures) {
                layers.add(layer(picture, homes, textures));
            }
            return IconSpec.sprite(layers.toArray(new Layer[0]));
        } catch (Throwable e) {
            report(item, "asking it for its picture: " + e);
            return null;
        }
    }

    private static IIcon single(Replayed r, ItemStack stack, int damage) throws Throwable {
        if (r.index != null) {
            return (IIcon) r.index.invokeWithArguments(r.copy, stack);
        }
        if (r.byDamage != null) {
            return (IIcon) r.byDamage.invokeWithArguments(r.copy, damage);
        }
        return IconSlots.getItem(r.copy);
    }

    private static int tint(MethodHandle handle, Object copy, ItemStack stack, int pass) {
        if (handle == null) {
            return -1;
        }
        try {
            return (Integer) handle.invokeWithArguments(copy, stack, pass);
        } catch (Throwable e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ blocks

    /**
     * A server never loads the grass and foliage colour maps, so a block that reads its colour from one answers black.
     * No block is really that colour: it gets what the maps hold for the inventory.
     */
    static int colourOfBlock(Block block, int colour) {
        if (colour != 0) {
            return colour;
        }
        Material material = block.getMaterial();
        return material == Material.leaves || material == Material.vine ? ItemIcons.FOLIAGE : ItemIcons.GRASS;
    }

    /**
     * What a block shows in the inventory, from its own {@code getIcon(side, meta)}: a cube (top, left, right) when
     * {@code cube}, otherwise the flat picture a block item uses. {@code null} when it cannot be replayed.
     */
    static IconSpec block(Block block, int meta, boolean cube, List<String> homes, List<ModTextures.Root> textures) {
        int[] modelMeta = new int[1];
        Block model = stairModel(block, modelMeta);
        if (model != null) {
            return stairs(model, modelMeta[0], cube, homes, textures);
        }
        Replayed replayed = replayed(block, true);
        if (replayed == null) {
            return null;
        }
        try {
            int tint = -1;
            if (replayed.blockColor != null) {
                tint = colourOfBlock(block, (Integer) replayed.blockColor.invokeWithArguments(replayed.copy, meta));
            }
            if (!cube) {
                Picture flat = block(replayed, 2, meta, tint);
                return flat == null ? null : IconSpec.sprite(layer(flat, homes, textures));
            }
            Picture top = block(replayed, TOP, meta, tint);
            Picture left = block(replayed, LEFT, meta, tint);
            Picture right = block(replayed, RIGHT, meta, tint);
            if (top == null || left == null || right == null) {
                report(block, "it registered no picture for a side");
                return null;
            }
            return IconSpec.cube(layer(top, homes, textures), layer(left, homes, textures), layer(right, homes, textures));
        } catch (Throwable e) {
            report(block, "asking it for its picture: " + e);
            return null;
        }
    }

    /** The icon another block shows on a side: a mod block's own copy answers, a vanilla block is read from the table. */
    static IIcon otherBlockIcon(Object object, int side, int meta) {
        if (!(object instanceof Block)) {
            return null;
        }
        Block block = (Block) object;
        Object registry = Block.blockRegistry.getNameForObject(block);
        String name = registry == null ? "" : registry.toString();
        try {
            if (name.isEmpty() || ModNames.namespace(name).equals("minecraft")) {
                IconSpec spec = ItemIcons.vanillaBlock(ModNames.path(name), meta);
                if (spec != null && spec.kind() != IconSpec.Kind.NONE) {
                    int face = spec.kind() == IconSpec.Kind.CUBE ? (side <= 1 ? 0 : side == 3 || side == 2 ? 1 : 2) : 0;
                    String texture = spec.faces().get(face).get(0).texture();
                    return IconRegister.icon(IconRegister.Atlas.BLOCKS, texture.substring(texture.indexOf('/') + 1));
                }
                String plain = ItemIcons.textureName(block);
                return plain == null ? null : IconRegister.icon(IconRegister.Atlas.BLOCKS, plain);
            }
            Replayed other = replayed(block, true);
            if (other == null) {
                return null;
            }
            IIcon icon = other.blockIcon != null ? (IIcon) other.blockIcon.invokeWithArguments(other.copy, side, meta)
                : IconSlots.getBlock(other.copy);
            return icon;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Stairs show what the block they are made of shows (a vanilla block's own method for it is gone from a server). */
    private static Block stairModel(Block block, int[] meta) {
        if (!(block instanceof net.minecraft.block.BlockStairs)) {
            return null;
        }
        try {
            java.lang.reflect.Field model = net.minecraft.block.BlockStairs.class.getDeclaredField("field_150149_b");
            java.lang.reflect.Field modelMeta = net.minecraft.block.BlockStairs.class.getDeclaredField("field_150151_M");
            model.setAccessible(true);
            modelMeta.setAccessible(true);
            meta[0] = modelMeta.getInt(block);
            return (Block) model.get(block);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    private static Picture block(Replayed r, int side, int meta, int tint) throws Throwable {
        IIcon icon = r.blockIcon != null ? (IIcon) r.blockIcon.invokeWithArguments(r.copy, side, meta)
            : IconSlots.getBlock(r.copy);
        return icon instanceof IconRegister.Named ? new Picture((IconRegister.Named) icon, tint) : null;
    }

    private static IconSpec stairs(Block model, int meta, boolean cube, List<String> homes, List<ModTextures.Root> textures) {
        IIcon top = otherBlockIcon(model, TOP, meta);
        IIcon left = otherBlockIcon(model, LEFT, meta);
        IIcon right = otherBlockIcon(model, RIGHT, meta);
        if (!(top instanceof IconRegister.Named) || !(left instanceof IconRegister.Named)
            || !(right instanceof IconRegister.Named)) {
            return null;
        }
        Layer topLayer = layer(new Picture((IconRegister.Named) top, -1), homes, textures);
        Layer leftLayer = layer(new Picture((IconRegister.Named) left, -1), homes, textures);
        Layer rightLayer = layer(new Picture((IconRegister.Named) right, -1), homes, textures);
        return cube ? IconSpec.cube(topLayer, leftLayer, rightLayer) : IconSpec.sprite(leftLayer);
    }

    // ------------------------------------------------------------------ shared

    private static void add(List<Picture> pictures, IIcon icon, int tint) {
        if (icon instanceof IconRegister.Named) {
            pictures.add(new Picture((IconRegister.Named) icon, tint));
        }
    }

    static Layer layer(Picture picture, List<String> homes, List<ModTextures.Root> textures) {
        String[] names = candidates(picture.icon.atlas().folder(), picture.icon.iconName(), homes, textures);
        int tint = picture.tint & 0xFFFFFF;
        return picture.tint == -1 || tint == 0xFFFFFF ? Layer.of(names) : Layer.tinted(tint, names);
    }

    /** The texture names for an icon name a mod registered: the ones its own files confirm first. */
    static String[] candidates(String folder, String iconName, List<String> homes, List<ModTextures.Root> textures) {
        if (iconName.indexOf('|') >= 0) { // "name|fallback": the first that exists is drawn
            Set<String> all = new LinkedHashSet<String>();
            for (String part : iconName.split("\\|")) {
                all.addAll(java.util.Arrays.asList(candidates(folder, part, homes, textures)));
            }
            return all.toArray(new String[0]);
        }
        Set<String> out = new LinkedHashSet<String>();
        for (ModTextures.Root root : textures) {
            out.addAll(root.find(folder, iconName, homes));
        }
        int colon = iconName.indexOf(':');
        if (colon >= 0) {
            out.add(ItemIcons.qualify(folder, iconName, "minecraft"));
            String domain = iconName.substring(0, colon);
            String lower = domain.toLowerCase(Locale.ROOT);
            if (!lower.equals(domain)) {
                out.add(lower + ":" + folder + "/" + iconName.substring(colon + 1));
            }
        } else {
            out.add("minecraft:" + folder + "/" + iconName);
            for (String home : homes) {
                out.add(home + ":" + folder + "/" + iconName);
            }
        }
        return out.toArray(new String[0]);
    }

    /** The copy of an item or block with its icons registered, or {@code null} when that cannot be done. */
    private static Replayed replayed(Object real, boolean block) {
        Optional<Replayed> known = CACHE.get(real);
        if (known == null) {
            known = Optional.ofNullable(build(real, block));
            CACHE.put(real, known);
        }
        return known.orElse(null);
    }

    private static Replayed build(Object real, boolean block) {
        try {
            Ghost ghost = Ghost.of(real.getClass());
            if (ghost == null) {
                return null;
            }
            Object copy = ghost.instance(real);
            MethodHandle spriteNumber = block ? null : ghost.method(MethodType.methodType(int.class), ITEM_ATLAS);
            IconRegister.Atlas atlas = block || spriteNumber != null && (Integer) spriteNumber.invokeWithArguments(copy) == 0
                ? IconRegister.Atlas.BLOCKS : IconRegister.Atlas.ITEMS;
            Object register = IconRegister.create(ghost, atlas);
            MethodHandle registerIcons = ghost.method(MethodType.methodType(void.class, ghost.registerType()),
                block ? BLOCK_REGISTER : ITEM_REGISTER);
            if (registerIcons != null) {
                registerIcons.invokeWithArguments(copy, register);
            } else {
                String name = block ? ItemIcons.textureName((Block) real) : ItemIcons.iconName((Item) real);
                if (name == null) {
                    return null;
                }
                IIcon icon = IconRegister.icon(atlas, name);
                if (block) {
                    IconSlots.putBlock(copy, icon);
                } else {
                    IconSlots.putItem(copy, icon);
                }
            }
            return new Replayed(ghost, copy, block);
        } catch (Throwable e) {
            report(real, "running its icon code: " + e);
            return null;
        }
    }
}
