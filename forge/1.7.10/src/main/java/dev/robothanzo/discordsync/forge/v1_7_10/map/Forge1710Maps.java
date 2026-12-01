package dev.robothanzo.discordsync.forge.v1_7_10.map;

import dev.robothanzo.discordsync.forge.v1_7_10.platform.ForgePlayer;
import dev.robothanzo.discordsync.core.image.MapPalette;
import dev.robothanzo.discordsync.core.platform.MapSupport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import net.minecraft.block.material.MapColor;
import net.minecraft.server.MinecraftServer;

import java.util.Arrays;

/**
 * Images on maps for 1.7.10: the map palette, and showing a picture in a player's hand through {@link MapViews}.
 *
 * <p>Nothing is stored in the world: no map data file is written and no map item is created, so pictures neither pile
 * up on disk nor use up map numbers, and a picture cannot be kept or passed on.
 */
public final class Forge1710Maps implements MapSupport {

    private final MapViews views;
    private volatile MapPalette palette;

    public Forge1710Maps(MinecraftServer server, PlatformLogger logger) {
        this.views = new MapViews(server, logger);
    }

    public MapViews views() {
        return views;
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
    public boolean show(PlatformPlayer player, byte[] pixels, String displayName, String description) {
        if (!(player instanceof ForgePlayer)) {
            return false;
        }
        return views.show(((ForgePlayer) player).handle(), pixels, displayName, description);
    }
}
