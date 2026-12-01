package io.github.robothanzo.discordsync.forge1710;

import io.github.robothanzo.discordsync.core.platform.CommandSource;
import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McText;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.MinecraftServer;

import java.util.Optional;

/** Whoever ran {@code /discord}: a player, the console, RCON or a command block. */
final class ForgeCommandSource implements CommandSource {

    private final ICommandSender sender;
    private final Forge1710Platform platform;

    ForgeCommandSource(ICommandSender sender, Forge1710Platform platform) {
        this.sender = sender;
        this.platform = platform;
    }

    @Override
    public String name() {
        return sender.getCommandSenderName();
    }

    @Override
    public boolean isConsole() {
        // Command blocks deliberately do not count: they only get the level they were given.
        return sender instanceof MinecraftServer || sender instanceof RConConsoleSource;
    }

    @Override
    public Optional<PlatformPlayer> player() {
        if (sender instanceof EntityPlayerMP) {
            return Optional.<PlatformPlayer>of(new ForgePlayer((EntityPlayerMP) sender, platform));
        }
        return Optional.empty();
    }

    @Override
    public int permissionLevel() {
        return isConsole() ? 4 : PermissionLevels.of(sender);
    }

    @Override
    public void sendMessage(final McText message) {
        platform.runOnServerThread(new Runnable() {
            @Override
            public void run() {
                sender.addChatMessage(TextConverter.toComponent(message));
            }
        });
    }
}
