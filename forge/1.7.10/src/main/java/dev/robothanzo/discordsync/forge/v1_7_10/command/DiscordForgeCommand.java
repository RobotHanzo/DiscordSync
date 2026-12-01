package dev.robothanzo.discordsync.forge.v1_7_10.command;

import dev.robothanzo.discordsync.forge.v1_7_10.chat.TextConverter;
import dev.robothanzo.discordsync.forge.v1_7_10.platform.Forge1710Platform;
import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;

import java.util.List;

/**
 * The {@code /discord} command. It is a thin shim: parsing, permissions, help and every subcommand live in the
 * core's {@code DiscordCommand} so they behave the same on every platform.
 */
public final class DiscordForgeCommand extends CommandBase {

    private final DiscordSyncCore core;
    private final Forge1710Platform platform;

    public DiscordForgeCommand(DiscordSyncCore core, Forge1710Platform platform) {
        this.core = core;
        this.platform = platform;
    }

    @Override
    public String getCommandName() {
        return "discord";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/discord help";
    }

    /** Everyone may run it; the core decides per subcommand (link/help/bugs are for all players). */
    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        try {
            core.commands().execute(new ForgeCommandSource(sender, platform), args);
        } catch (RuntimeException e) {
            platform.logger().error("/discord failed", e);
            sender.addChatMessage(TextConverter.toComponent(
                McText.of("Something went wrong running that command. Check the server log.").color(McColor.RED)));
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        return core.commands().complete(new ForgeCommandSource(sender, platform), args);
    }
}
