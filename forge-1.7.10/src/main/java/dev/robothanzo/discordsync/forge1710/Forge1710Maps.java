package dev.robothanzo.discordsync.forge1710;

import dev.robothanzo.discordsync.core.image.MapPalette;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import net.minecraft.block.material.MapColor;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapData;

import java.util.Arrays;

/**
 * Images on maps for 1.7.10.
 *
 * <p>A map item is just {@code filled_map} whose damage value is the id of a {@code MapData} saved in the world
 * ({@code data/map_<id>.dat}). We create that data ourselves with the picture's pixels and hand out items pointing at
 * it. Vanilla then streams the pixels to the client (a column per tick), exactly as for a map the player drew.
 *
 * <p>Two details keep it from misbehaving:
 * <ul>
 *   <li>The map is given a dimension that does not exist. {@code ItemMap.updateMapData} only repaints a map from the
 *       terrain when the holder is in the map's dimension, so this is what stops the player walking around from
 *       painting over the picture (1.7.10 has no way to lock a map).</li>
 *   <li>Map ids live in the item's damage, a {@code short}, and vanilla's counter silently wraps past 32767, which
 *       would overwrite old maps. We stop well before that.</li>
 * </ul>
 */
final class Forge1710Maps implements MapSupport {

    /** No dimension has this id, so a map showing a picture is never mistaken for a map of the surroundings. */
    static final int NO_DIMENSION = Integer.MIN_VALUE;
    /** Stay far from the short overflow at 32767. */
    static final int MAX_MAP_ID = 32000;

    private final MinecraftServer server;
    private final PlatformLogger logger;
    private volatile MapPalette palette;

    Forge1710Maps(MinecraftServer server, PlatformLogger logger) {
        this.server = server;
        this.logger = logger;
    }

    @Override
    public MapPalette palette() {
        MapPalette built = palette;
        if (built == null) {
            built = paletteOf(MapColor.mapColorArray);
            palette = built;
        }
        return built;
    }

    /** 1.7.10 has 36 base colors (ids 0-35) in a 64 slot table; slots that were never filled stay unused. */
    static MapPalette paletteOf(MapColor[] table) {
        int[] base = new int[table.length];
        Arrays.fill(base, -1);
        for (MapColor color : table) {
            if (color != null) {
                base[color.colorIndex] = color.colorValue;
            }
        }
        return MapPalette.fromBaseColors(base);
    }

    @Override
    public int give(PlatformPlayer player, byte[] pixels, int knownMapId, String displayName, String description) {
        if (!(player instanceof ForgePlayer) || pixels.length != 128 * 128) {
            return -1;
        }
        EntityPlayerMP target = ((ForgePlayer) player).handle();
        World world = server.worldServerForDimension(0);
        int id = reuse(world, pixels, knownMapId);
        if (id < 0) {
            id = create(world, pixels);
            if (id < 0) {
                return -1;
            }
        }

        ItemStack stack = new ItemStack(Items.filled_map, 1, id);
        stack.setStackDisplayName(displayName);
        NBTTagList lore = new NBTTagList();
        lore.appendTag(new NBTTagString(description));
        NBTTagCompound display = stack.getTagCompound().getCompoundTag("display");
        display.setTag("Lore", lore);
        if (!target.inventory.addItemStackToInventory(stack)) {
            target.dropPlayerItemWithRandomChoice(stack, false); // inventory full: drop it at their feet
        }
        return id;
    }

    /** The id of the earlier map when it still shows exactly these pixels, otherwise -1. */
    private static int reuse(World world, byte[] pixels, int knownMapId) {
        if (knownMapId < 0) {
            return -1;
        }
        MapData existing = (MapData) world.loadItemData(MapData.class, "map_" + knownMapId);
        return existing != null && Arrays.equals(existing.colors, pixels) ? knownMapId : -1;
    }

    private int create(World world, byte[] pixels) {
        int id = world.getUniqueDataId("map");
        if (id >= MAX_MAP_ID) {
            logger.warn("Cannot create another picture map: map id " + id + " is close to the limit of 32767 that "
                + "Minecraft 1.7.10 supports. Pictures that were already turned into maps keep working.");
            return -1;
        }
        String name = "map_" + id;
        MapData data = new MapData(name);
        data.scale = 0;
        data.dimension = NO_DIMENSION;
        data.xCenter = 0;
        data.zCenter = 0;
        System.arraycopy(pixels, 0, data.colors, 0, data.colors.length);
        data.markDirty();
        world.setItemData(name, data);
        return id;
    }
}
