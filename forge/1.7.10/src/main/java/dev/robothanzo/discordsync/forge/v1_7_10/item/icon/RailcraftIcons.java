package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;

/** Advanced Railcraft tanks choose each inventory face from a texture sheet. */
final class RailcraftIcons {
    private static final String POST = "Railcraft:post.metal";
    private static final String BRICK = "Railcraft:brick.";

    private RailcraftIcons() {
    }

    /**
     * The texture of a block whose icons a client cuts out of one sheet: a metal post takes the tile of its colour, a
     * brick the tile of its variant. {@code null} for any other block, or when the sheet is not among the mod's files.
     */
    static IconSpec sheet(String registry, int meta, List<ModTextures.Root> roots) {
        boolean post = registry.equals(POST);
        if (!post && !registry.startsWith(BRICK)) {
            return null;
        }
        int tiles = post ? 16 : 6;
        String name = post ? "post.metal.painted" : "brick." + registry.substring(BRICK.length());
        for (ModTextures.Root root : roots) {
            List<String> found = root.find("blocks", "railcraft:" + name, Collections.<String>emptyList());
            if (!found.isEmpty()) {
                Layer face = Layer.tile(tiles, 1, meta >= 0 && meta < tiles ? meta : 0, found.get(0));
                return IconSpec.cube(face, face, face);
            }
        }
        return null;
    }

    static IconSpec tank(Block block, String registry, int meta, List<ModTextures.Root> roots) {
        if (!registry.equals("Railcraft:machine.zeta") && !registry.equals("Railcraft:machine.eta")) {
            return null;
        }
        try {
            Class<?> blockType = block.getClass();
            ClassLoader loader = blockType.getClassLoader();
            Class<?> proxyType = Class.forName("mods.railcraft.common.blocks.machine.IMachineProxy", false, loader);
            Class<?> machineType = Class.forName("mods.railcraft.common.blocks.machine.IEnumMachine", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            // The proxy interface also declares registerIcons, whose parameter class is absent on a server.
            MethodHandle getProxy = lookup.findVirtual(blockType, "getMachineProxy", MethodType.methodType(proxyType));
            MethodHandle getMachine = lookup.findVirtual(proxyType, "getMachine", MethodType.methodType(machineType, int.class));
            Object machine = getMachine.invokeWithArguments(getProxy.invokeWithArguments(block), meta);
            if (machine == null) {
                return null;
            }
            Class<?> type = machine.getClass();
            Field tag = type.getDeclaredField("tag");
            Field textureInfo = type.getDeclaredField("textureInfo");
            tag.setAccessible(true);
            textureInfo.setAccessible(true);
            int[] tiles = (int[]) textureInfo.get(machine);
            if (tiles == null || tiles.length < 3) {
                return null;
            }
            String name = "railcraft:" + tag.get(machine);
            String[] candidates = IconReplay.candidates("blocks", name, ModTextures.homes("Railcraft"), roots);
            return IconSpec.cube(face(tiles, IconReplay.TOP, candidates), face(tiles, IconReplay.LEFT, candidates),
                face(tiles, IconReplay.RIGHT, candidates));
        } catch (Throwable e) {
            return null;
        }
    }

    private static Layer face(int[] tiles, int side, String[] names) {
        int index = side + 2 < tiles.length ? side + 2 : 2;
        return Layer.tile(tiles[0], tiles[1], tiles[index], names);
    }
}
