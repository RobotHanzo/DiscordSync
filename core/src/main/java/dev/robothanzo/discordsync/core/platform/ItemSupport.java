package dev.robothanzo.discordsync.core.platform;

import dev.robothanzo.discordsync.core.item.ClassicItemRenderer;
import dev.robothanzo.discordsync.core.item.ItemRenderer;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;

import java.util.Optional;

/**
 * Everything item-related that depends on the Minecraft version: reading what a player holds, working out its
 * tooltip text and which textures make up its icon, and which renderer draws it. A platform that does not implement
 * this simply has no {@code [item]} support.
 *
 * <p>On a modded platform (Forge, Fabric, ...) the snapshot must name the mod an item comes from
 * ({@link ItemSnapshot#modName()}), and the icon must point at the mod's own textures; the core finds them through
 * {@link Platform#modAssets()}. Plugin platforms (Spigot, Paper) cannot add items, so they leave the mod name empty.
 */
public interface ItemSupport {

    /**
     * What the player is holding. Must only be called on the server thread. Empty for an empty hand.
     */
    Optional<ItemSnapshot> heldItem(PlatformPlayer player);

    /**
     * The renderer for this version's visual style. The default draws what Minecraft 1.7.10 up to 1.20 look like
     * (dark purple-framed tooltip, bitmap font, flat sprites and isometric block icons).
     */
    default ItemRenderer renderer() {
        return new ClassicItemRenderer();
    }
}
