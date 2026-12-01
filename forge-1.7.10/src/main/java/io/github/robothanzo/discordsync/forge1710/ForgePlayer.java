package io.github.robothanzo.discordsync.forge1710;

import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McText;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.UUID;

/** A 1.7.10 server player seen through the core's {@link PlatformPlayer}. */
final class ForgePlayer implements PlatformPlayer {

    private final EntityPlayerMP player;
    private final Forge1710Platform platform;

    ForgePlayer(EntityPlayerMP player, Forge1710Platform platform) {
        this.player = player;
        this.platform = platform;
    }

    @Override
    public UUID uuid() {
        return player.getGameProfile().getId();
    }

    @Override
    public String name() {
        return player.getCommandSenderName();
    }

    @Override
    public int permissionLevel() {
        return PermissionLevels.of(player);
    }

    @Override
    public void sendMessage(final McText message) {
        platform.runOnServerThread(new Runnable() {
            @Override
            public void run() {
                player.addChatMessage(TextConverter.toComponent(message));
            }
        });
    }

    @Override
    public void kick(McText reason) {
        // kickPlayerFromServer takes the reason as a legacy string; "\n" and section-sign codes are honoured.
        player.playerNetServerHandler.kickPlayerFromServer(reason.toLegacy());
    }

    EntityPlayerMP handle() {
        return player;
    }
}
