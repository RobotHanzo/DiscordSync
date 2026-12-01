package dev.robothanzo.discordsync.forge.v1_7_10.event;

import dev.robothanzo.discordsync.forge.v1_7_10.chat.ChatItemReplacer;
import dev.robothanzo.discordsync.forge.v1_7_10.map.MapViews;
import dev.robothanzo.discordsync.forge.v1_7_10.platform.Forge1710Platform;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.ItemToken;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.stats.Achievement;
import net.minecraft.stats.StatisticsFile;
import net.minecraft.util.StatCollector;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AchievementEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import java.util.Optional;

/**
 * Events on Forge's main bus: chat, deaths and achievements ("advancements" before 1.12).
 *
 * <p>All handlers run at the lowest priority and ignore cancelled events, so a mute or anti-spam mod that cancels a
 * chat line also keeps it out of Discord.
 *
 * <p>Must be {@code public}: FML generates a dispatcher class in its own package that calls these methods
 * directly, which fails with an {@code IllegalAccessError} for package-private handlers.
 */
public final class ForgeEventHandler {

    private final DiscordSyncCore core;
    private final Forge1710Platform platform;

    public ForgeEventHandler(DiscordSyncCore core, Forge1710Platform platform) {
        this.core = core;
        this.platform = platform;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onChat(ServerChatEvent event) {
        EntityPlayerMP player = FmlEventHandler.asServerPlayer(event.player);
        if (player == null) {
            return;
        }
        ItemSnapshot item = null;
        try {
            item = shareItem(event, player);
        } catch (RuntimeException | LinkageError e) {
            // Sharing an item is a bonus: whatever goes wrong with it, the chat line must still go through.
            platform.logger().error("Could not share the held item in chat", e);
        }
        core.onPlayerChat(platform.wrap(player), event.message, item);
    }

    /**
     * Replaces the item token in the line that is about to be broadcast with the player's held item, and returns what
     * was shared (for Discord), or {@code null} when the line has no token or the hand is empty.
     */
    private ItemSnapshot shareItem(ServerChatEvent event, EntityPlayerMP player) {
        DiscordSyncConfig config = core.config();
        String token = config.get(Options.ITEMS_ENABLED) ? config.get(Options.ITEMS_TOKEN) : "";
        if (token.isEmpty() || !ItemToken.contains(event.message, token)) {
            return null;
        }
        Optional<ItemSnapshot> held = platform.items().heldItem(player, config.get(Options.ITEMS_MOD_TOOLTIPS),
            config.get(Options.ITEMS_MOD_ICONS));
        if (!held.isPresent()) {
            return null;
        }
        event.component = ChatItemReplacer.replace(event.component, token, held.get());
        return held.get();
    }

    /**
     * A click with the item in hand (use, place, dig): the player is done looking at a picture shown in their hand.
     * Cancelled clicks count too, they were clicks all the same.
     */
    @SubscribeEvent(receiveCanceled = true)
    public void onInteract(PlayerInteractEvent event) {
        EntityPlayerMP player = FmlEventHandler.asServerPlayer(event.entityPlayer);
        if (player != null) {
            platform.mapViews().interrupted(player);
        }
    }

    @SubscribeEvent(receiveCanceled = true)
    public void onAttack(AttackEntityEvent event) {
        EntityPlayerMP player = FmlEventHandler.asServerPlayer(event.entityPlayer);
        if (player != null) {
            platform.mapViews().interrupted(player);
        }
    }

    /** The stand-in for a picture must never become an item in the world (see {@link MapViews}). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemSpawn(EntityJoinWorldEvent event) {
        if (event.entity instanceof EntityItem && MapViews.isView((EntityItem) event.entity)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDeath(LivingDeathEvent event) {
        if (!(event.entityLiving instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP player = FmlEventHandler.asServerPlayer((EntityPlayerMP) event.entityLiving);
        if (player == null) {
            return;
        }
        // The same sentence vanilla is about to broadcast, e.g. "Steve was slain by Zombie".
        String message = player.func_110142_aN().func_151521_b().getUnformattedText();
        core.onPlayerDeath(platform.wrap(player), message);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onAchievement(AchievementEvent event) {
        EntityPlayerMP player = event.entityPlayer instanceof EntityPlayerMP
            ? FmlEventHandler.asServerPlayer(event.entityPlayer) : null;
        if (player == null) {
            return;
        }
        Achievement achievement = event.achievement;
        StatisticsFile stats = player.func_147099_x();
        // The event fires every time the trigger happens, not only the first time: announce first unlocks only,
        // and only when the parent achievement is already unlocked (otherwise vanilla ignores it too).
        if (stats.hasAchievementUnlocked(achievement) || !stats.canUnlockAchievement(achievement)) {
            return;
        }
        core.onPlayerAdvancement(platform.wrap(player), achievement.func_150951_e().getUnformattedText(),
            describe(achievement));
    }

    /**
     * Achievement.getDescription() is client-only (stripped on a dedicated server), so read the translation
     * directly. Its key follows the vanilla convention {@code <id>.desc}; mods that do not ship one get "".
     */
    private static String describe(Achievement achievement) {
        String key = achievement.statId + ".desc";
        String text = StatCollector.translateToLocal(key);
        return text.equals(key) ? "" : text;
    }
}
