package dev.robothanzo.discordsync.forge.v1_7_10.event;

import dev.robothanzo.discordsync.forge.v1_7_10.platform.Forge1710Platform;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.platform.DisconnectInfo;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.common.util.FakePlayer;

/**
 * Events on FML's own bus: players joining/leaving and the server tick.
 *
 * <p>Must be {@code public}: FML generates a dispatcher class in its own package that calls these methods
 * directly, which fails with an {@code IllegalAccessError} for package-private handlers.
 */
public final class FmlEventHandler {

    private final DiscordSyncCore core;
    private final Forge1710Platform platform;

    public FmlEventHandler(DiscordSyncCore core, Forge1710Platform platform) {
        this.core = core;
        this.platform = platform;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            platform.drainTasks();
        } else {
            core.onServerTick();
            platform.tickFinished();
        }
    }

    /** Watches a picture shown in a hand: when the player moves on, their real item is put back. */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != Side.SERVER) {
            return;
        }
        EntityPlayerMP player = asServerPlayer(event.player);
        if (player != null) {
            try {
                platform.mapViews().tick(player);
            } catch (RuntimeException e) {
                platform.logger().error("Could not check the picture in a player's hand", e);
            }
        }
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        EntityPlayerMP player = asServerPlayer(event.player);
        if (player == null) {
            return;
        }
        platform.mapViews().removeStrays(player);
        platform.playerJoined(player);
        core.onPlayerJoin(platform.wrap(player));
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        EntityPlayerMP player = asServerPlayer(event.player);
        if (player == null) {
            return;
        }
        platform.mapViews().forget(player);
        platform.playerLeft(player);
        core.onPlayerQuit(platform.wrap(player), disconnectInfo(player));
    }

    /**
     * Why did the player leave? The connection remembers the message it was closed with ("Timed out",
     * "End of stream", a kick reason, ...); the core classifies it.
     */
    private static DisconnectInfo disconnectInfo(EntityPlayerMP player) {
        try {
            NetHandlerPlayServer handler = player.playerNetServerHandler;
            NetworkManager network = handler == null ? null : handler.netManager;
            IChatComponent reason = network == null ? null : network.getExitMessage();
            if (reason == null) {
                return DisconnectInfo.quit();
            }
            String key = reason instanceof ChatComponentTranslation ? ((ChatComponentTranslation) reason).getKey() : null;
            return DisconnectInfo.classify(key, reason.getUnformattedText());
        } catch (RuntimeException e) {
            return DisconnectInfo.quit();
        }
    }

    /** Real players only: other mods' fake players must not show up in Discord. */
    static EntityPlayerMP asServerPlayer(EntityPlayer player) {
        if (player instanceof EntityPlayerMP && !(player instanceof FakePlayer)) {
            return (EntityPlayerMP) player;
        }
        return null;
    }
}
