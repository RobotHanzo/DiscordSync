package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import dev.robothanzo.discordsync.forge.v1_7_10.item.ghost.IconRegister;
import net.minecraft.block.Block;
import net.minecraft.util.IIcon;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Builds the inventory faces of GregTech and BartWorks blocks that supply layers through IBlockWithTextures. */
final class GregTechBlockIcons {
    private static final List<String> HOMES = ModTextures.homes("gregtech");

    /** The block every GregTech machine, hatch, cable and pipe is a meta value of (renamed after GTNH 2.8). */
    private static final String[] MACHINE_BLOCKS = {"gregtech.common.blocks.BlockMachines",
        "gregtech.common.blocks.GT_Block_Machines"};

    private GregTechBlockIcons() {
    }

    /**
     * Whether this is GregTech's machine block. A machine's overlays (the front, the pipe sides, the display) are handed
     * to its constructor and kept only by a client: a dedicated server drops them, so all that is left of the block is
     * its plain casing and every machine would look like one gray cube. Its real picture needs a client's renderer.
     */
    static boolean isMachine(Block block) {
        for (Class<?> type = block == null ? null : block.getClass(); type != null; type = type.getSuperclass()) {
            for (String name : MACHINE_BLOCKS) {
                if (type.getName().equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    static IconSpec block(Block block, int meta, List<ModTextures.Root> roots) {
        return block(block, meta, roots, false);
    }

    /**
     * Only the first texture of each face of the block's inventory textures. An ore block's faces are the stone type it
     * sits in (first) and the ore on top of it (second), and what a game asks the block for with {@code getIcon} is the
     * first of the two; so this is the stone without the ore. Null when that stone has no picture of its own, which
     * is not a reason to draw the ore instead.
     */
    static IconSpec base(Block block, int meta, List<ModTextures.Root> roots) {
        return block(block, meta, roots, true);
    }

    private static IconSpec block(Block block, int meta, List<ModTextures.Root> roots, boolean baseOnly) {
        try {
            Method method = block.getClass().getMethod("getInventoryTextures", int.class);
            if (!method.getReturnType().getName().equals("[[Lgregtech.api.interfaces.ITexture;")) {
                return null;
            }
            Object[][] faces = (Object[][]) method.invoke(block, meta);
            if (faces == null || faces.length <= IconReplay.RIGHT) {
                return null;
            }
            List<Layer> top = face(baseOnly ? first(faces[IconReplay.TOP]) : faces[IconReplay.TOP], IconReplay.TOP, roots);
            List<Layer> left = face(baseOnly ? first(faces[IconReplay.LEFT]) : faces[IconReplay.LEFT], IconReplay.LEFT, roots);
            List<Layer> right = face(baseOnly ? first(faces[IconReplay.RIGHT]) : faces[IconReplay.RIGHT], IconReplay.RIGHT,
                roots);
            return top.isEmpty() || left.isEmpty() || right.isEmpty() ? null : IconSpec.cube(top, left, right, 1.0);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Object[] first(Object[] textures) {
        return textures == null || textures.length == 0 ? null : new Object[] {textures[0]};
    }

    private static List<Layer> face(Object[] textures, int side, List<ModTextures.Root> roots)
        throws ReflectiveOperationException {
        List<Layer> layers = new ArrayList<Layer>();
        if (textures != null) {
            for (Object texture : textures) {
                addTexture(layers, texture, side, roots);
            }
        }
        return layers;
    }

    private static void addTexture(List<Layer> layers, Object texture, int side, List<ModTextures.Root> roots)
        throws ReflectiveOperationException {
        if (texture == null) {
            return;
        }
        Object container = GregTechIcons.field(texture, "mIconContainer");
        if (container == null) {
            Object children = GregTechIcons.field(texture, "mTextures");
            if (children instanceof Object[]) {
                for (Object child : (Object[]) children) {
                    addTexture(layers, child, side, roots);
                }
            }
            return;
        }
        IIcon icon = GregTechIcons.container(container, false);
        if (icon == null && container.getClass().getName().equals("gregtech.api.enums.StoneType$1")) {
            icon = stoneIcon(container, side);
        }
        Object rgba = GregTechIcons.field(texture, "mRGBa");
        int tint = rgba instanceof short[] ? GregTechIcons.tint((short[]) rgba) : -1;
        add(layers, icon, tint, roots);
        add(layers, GregTechIcons.container(container, true), -1, roots);
    }

    /** Some ore bases delegate the icon to the actual stone block registered by another mod. */
    private static IIcon stoneIcon(Object container, int side) throws ReflectiveOperationException {
        Object stone = GregTechIcons.field(container, "this$0");
        if (stone == null) {
            return null;
        }
        Method getStone = stone.getClass().getMethod("getStone");
        Object blockMeta = getStone.invoke(stone);
        if (blockMeta == null) {
            return null;
        }
        Class<?> type = getStone.getReturnType();
        Block block = (Block) type.getMethod("getBlock").invoke(blockMeta);
        int meta = (Integer) type.getMethod("getBlockMeta").invoke(blockMeta);
        return IconReplay.otherBlockIcon(block, side, meta);
    }

    private static void add(List<Layer> layers, IIcon icon, int tint, List<ModTextures.Root> roots) {
        if (icon instanceof IconRegister.Named) {
            layers.add(IconReplay.layer(new IconReplay.Picture((IconRegister.Named) icon, tint), HOMES, roots));
        }
    }
}
