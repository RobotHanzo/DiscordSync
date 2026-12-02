package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;
import net.minecraft.block.Block;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.List;

/** Advanced Railcraft tanks choose each inventory face from a texture sheet. */
final class RailcraftIcons {
    private RailcraftIcons() {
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
