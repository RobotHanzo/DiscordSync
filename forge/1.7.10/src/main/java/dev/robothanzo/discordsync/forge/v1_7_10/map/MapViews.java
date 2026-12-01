package dev.robothanzo.discordsync.forge.v1_7_10.map;

import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.network.play.server.S34PacketMaps;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shows a picture on a map in a player's hand, on their own screen only.
 *
 * <p>The server never has the map. It sends the client the pixels (as if a map were being updated) and a "set slot"
 * packet that makes the held slot look like a filled map. What the player really holds stays untouched in the
 * server's inventory, so nothing can be lost, and there is no map item anywhere that could be taken, dropped, put in
 * a chest or kept: the picture exists only on that one screen. When the player changes slot, clicks, opens
 * something, uses or drops the item, or the real stack changes for any reason, the real item is sent back to their
 * screen.
 *
 * <p>The one way a client can push an item onto the server is the creative inventory, which trusts whatever stack it
 * is sent. The picture carries a tag ({@link #VIEW_TAG}) so that it can be told apart, and anything carrying it is
 * removed from inventories (for a few seconds after a picture was on screen, and on login) and can never be spawned
 * as an item entity.
 *
 * <p>Everything here runs on the server thread.
 */
public final class MapViews {

    /** NBT tag on the stack that stands for a picture. Nothing with it may exist on the server. */
    static final String VIEW_TAG = "DiscordSyncView";
    /**
     * Map ids the client files a picture's pixels under: the top of what an item's damage value can hold, where no
     * real map will ever be (real maps are numbered upwards from 0). They only exist on that client, and are used
     * round robin so that a new picture never shares an id with the one before it.
     */
    static final int FIRST_VIEW_ID = 32640;
    static final int VIEW_IDS = 128;
    /** The first hotbar slot in the number of the player's own container (0 result, 1-4 crafting, 5-8 armor, 9-35). */
    static final int HOTBAR_FIRST_SLOT = 36;
    /** How long after a picture was on screen inventories are still checked for strays: a client may be that far behind. */
    private static final int WATCH_TICKS = 100;
    private static final int MAP_SIZE = 128;

    /** One picture currently shown to a player. */
    private static final class View {
        final EntityPlayerMP player;
        final NetHandlerPlayServer connection;
        final int slot;
        final int dimension;
        /** A copy of what they really held when the picture appeared. */
        final ItemStack held;

        View(EntityPlayerMP player, int slot) {
            this.player = player;
            this.connection = player.playerNetServerHandler;
            this.slot = slot;
            this.dimension = player.dimension;
            ItemStack real = player.inventory.getStackInSlot(slot);
            this.held = real == null ? null : real.copy();
        }
    }

    private final MinecraftServer server;
    private final PlatformLogger logger;
    private final ConcurrentHashMap<UUID, View> views = new ConcurrentHashMap<UUID, View>();
    /** Players whose inventories are still checked, and until which server tick. */
    private final ConcurrentHashMap<UUID, Integer> watched = new ConcurrentHashMap<UUID, Integer>();
    private int nextId;

    MapViews(MinecraftServer server, PlatformLogger logger) {
        this.server = server;
        this.logger = logger;
    }

    // ------------------------------------------------------------------ showing

    /** Puts the picture in the player's hand on their screen. Returns false when they cannot be sent anything. */
    boolean show(EntityPlayerMP player, byte[] pixels, String name, String description) {
        NetHandlerPlayServer connection = player.playerNetServerHandler;
        if (connection == null || player.isDead || pixels.length != MAP_SIZE * MAP_SIZE) {
            return false;
        }
        UUID who = id(player);
        View earlier = views.get(who);
        if (earlier != null) {
            restore(earlier); // what they really hold goes back before the next picture
        }

        int id = FIRST_VIEW_ID + nextId;
        nextId = (nextId + 1) % VIEW_IDS;
        int slot = player.inventory.currentItem;
        View view = new View(player, slot);
        for (byte[] column : columns(pixels)) {
            connection.sendPacket(new S34PacketMaps(id, column));
        }
        connection.sendPacket(new S2FPacketSetSlot(0, HOTBAR_FIRST_SLOT + slot, stackFor(id, name, description)));
        views.put(who, view);
        watched.put(who, server.getTickCounter() + WATCH_TICKS);
        return true;
    }

    /**
     * The map update packets for a picture: vanilla sends a map one column at a time ({@code 0, x, y, pixels...}, the
     * pixels running down from row y).
     */
    static List<byte[]> columns(byte[] pixels) {
        List<byte[]> out = new ArrayList<byte[]>(MAP_SIZE);
        for (int x = 0; x < MAP_SIZE; x++) {
            byte[] column = new byte[3 + MAP_SIZE];
            column[0] = 0;
            column[1] = (byte) x;
            column[2] = 0;
            for (int y = 0; y < MAP_SIZE; y++) {
                column[3 + y] = pixels[y * MAP_SIZE + x];
            }
            out.add(column);
        }
        return out;
    }

    private static ItemStack stackFor(int mapId, String name, String description) {
        ItemStack stack = new ItemStack(Items.filled_map, 1, mapId);
        stack.setStackDisplayName(name);
        NBTTagCompound tag = stack.getTagCompound();
        tag.setBoolean(VIEW_TAG, true);
        NBTTagList lore = new NBTTagList();
        lore.appendTag(new NBTTagString(description));
        tag.getCompoundTag("display").setTag("Lore", lore);
        return stack;
    }

    // ------------------------------------------------------------------ putting the real item back

    /** The player did something that means they are done looking: put the real item back on their screen. */
    public void interrupted(EntityPlayerMP player) {
        View view = views.get(id(player));
        if (view != null) {
            restore(view);
        }
    }

    /** Called every tick for every player, after the player has been updated. */
    public void tick(EntityPlayerMP player) {
        if (views.isEmpty() && watched.isEmpty()) {
            return;
        }
        UUID who = id(player);
        View view = views.get(who);
        if (view != null) {
            if (view.player != player || view.connection != player.playerNetServerHandler || player.isDead
                || view.dimension != player.dimension) {
                views.remove(who); // a new body or connection got a fresh copy of the inventory; nothing to put back
            } else if (shouldRestore(player, view)) {
                restore(view);
            }
        }
        Integer until = watched.get(who);
        if (until != null) {
            if (server.getTickCounter() > until && !views.containsKey(who)) {
                watched.remove(who);
            } else {
                removeStrays(player);
            }
        }
    }

    private static boolean shouldRestore(EntityPlayerMP player, View view) {
        InventoryPlayer inventory = player.inventory;
        return inventory.currentItem != view.slot                       // another slot was picked
            || player.openContainer != player.inventoryContainer         // a chest, furnace, ... was opened
            || player.isUsingItem()                                      // eating, drawing a bow, blocking
            || (player.isSwingInProgress && player.swingProgressInt == 0) // a click that swings (attack, dig, place)
            || !ItemStack.areItemStacksEqual(view.held, inventory.getStackInSlot(view.slot)); // it changed
    }

    private void restore(View view) {
        UUID who = id(view.player);
        if (views.remove(who, view)) {
            watched.put(who, server.getTickCounter() + WATCH_TICKS);
            if (view.connection != null && view.connection == view.player.playerNetServerHandler) {
                view.connection.sendPacket(new S2FPacketSetSlot(0, HOTBAR_FIRST_SLOT + view.slot,
                    view.player.inventory.getStackInSlot(view.slot)));
            }
        }
    }

    /** A player left: whatever was on their screen is gone with the connection. */
    public void forget(EntityPlayerMP player) {
        views.remove(id(player));
        watched.remove(id(player));
    }

    // ------------------------------------------------------------------ strays

    /** Whether a stack is the stand-in for a picture. */
    public static boolean isView(ItemStack stack) {
        return stack != null && stack.getItem() == Items.filled_map && stack.hasTagCompound()
            && stack.getTagCompound().getBoolean(VIEW_TAG);
    }

    /** Whether an item on the ground is the stand-in for a picture. */
    public static boolean isView(EntityItem entity) {
        return entity != null && isView(entity.getEntityItem());
    }

    /** Takes any stand-in out of the player's inventory and cursor (they can only get there from a creative client). */
    public void removeStrays(EntityPlayerMP player) {
        InventoryPlayer inventory = player.inventory;
        boolean removed = false;
        for (int i = 0; i < inventory.mainInventory.length; i++) {
            if (isView(inventory.mainInventory[i])) {
                inventory.mainInventory[i] = null;
                removed = true;
            }
        }
        for (int i = 0; i < inventory.armorInventory.length; i++) {
            if (isView(inventory.armorInventory[i])) {
                inventory.armorInventory[i] = null;
                removed = true;
            }
        }
        if (isView(inventory.getItemStack())) {
            inventory.setItemStack(null);
            removed = true;
        }
        if (removed) {
            logger.warn(player.getCommandSenderName() + " tried to keep a Discord picture as an item (only a creative "
                + "client can); it was removed.");
            player.sendContainerToPlayer(player.inventoryContainer);
            player.updateHeldItem();
        }
    }

    private static UUID id(EntityPlayerMP player) {
        return player.getGameProfile().getId();
    }
}
