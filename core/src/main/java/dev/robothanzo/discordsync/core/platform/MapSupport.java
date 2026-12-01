package dev.robothanzo.discordsync.core.platform;

import dev.robothanzo.discordsync.core.image.MapPalette;

/**
 * Showing pictures on in-game maps. Which colors a map can display and how a map reaches a player's screen depend on
 * the Minecraft version, so the platform provides them. A platform that does not implement this simply cannot show
 * Discord images in game.
 *
 * <p>A picture is only <em>shown</em>: it replaces what the player holds on their own screen, for as long as they keep
 * looking at it, and nothing is ever added to their inventory. That keeps a picture from being kept, traded, put in a
 * frame or duplicated, and means nothing the player owns can be lost.
 */
public interface MapSupport {

    /** The colors a map can show in this Minecraft version. */
    MapPalette palette();

    /**
     * Shows the picture in the player's hand, on their screen only. The item they really hold must stay exactly as it
     * is, and the platform must put it back on their screen when they change slot, click, open something or do
     * anything else that makes it matter. Showing another picture first puts the real item back. Must only be called
     * on the server thread.
     *
     * @param pixels      128x128 map color bytes, row by row
     * @param displayName the name shown for the item
     * @param description a line of text shown under the name
     * @return {@code false} when the picture could not be shown (the platform logs why)
     */
    boolean show(PlatformPlayer player, byte[] pixels, String displayName, String description);
}
