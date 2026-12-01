package dev.robothanzo.discordsync.core.platform;

import dev.robothanzo.discordsync.core.image.MapPalette;

/**
 * Showing pictures on in-game maps. Which colors a map can display, how map data is stored and how a map item is
 * built all depend on the Minecraft version, so the platform provides them. A platform that does not implement this
 * simply cannot show Discord images in game.
 */
public interface MapSupport {

    /** The colors a map can show in this Minecraft version. */
    MapPalette palette();

    /**
     * Makes sure a map showing exactly these pixels exists and puts one copy into the player's inventory (dropping it
     * at their feet when the inventory is full). Must only be called on the server thread.
     *
     * @param pixels      128x128 map color bytes, row by row
     * @param knownMapId  the id this method returned for the same pixels earlier, or {@code -1}; reused when that map
     *                    still shows exactly these pixels, so repeated requests do not create more maps
     * @param displayName the item's name
     * @param description a line of text shown under the name
     * @return the id of the map, or {@code -1} when no map could be created (the platform logs why)
     */
    int give(PlatformPlayer player, byte[] pixels, int knownMapId, String displayName, String description);
}
