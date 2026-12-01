package dev.robothanzo.discordsync.forge.v1_7_10.command;

import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/** A console-level command sender that records what the command prints, for Discord's {@code /console}. */
public final class CapturingCommandSender implements ICommandSender {

    private final MinecraftServer server;
    private final List<String> lines = new ArrayList<String>();

    public CapturingCommandSender(MinecraftServer server) {
        this.server = server;
    }

    public List<String> lines() {
        return lines;
    }

    @Override
    public String getCommandSenderName() {
        return "DiscordSync";
    }

    @Override
    public IChatComponent func_145748_c_() {
        return new ChatComponentText("DiscordSync");
    }

    @Override
    public void addChatMessage(IChatComponent message) {
        lines.add(message.getUnformattedText());
    }

    @Override
    public boolean canCommandSenderUseCommand(int permissionLevel, String command) {
        return true;
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates(0, 0, 0);
    }

    @Override
    public World getEntityWorld() {
        return server.getEntityWorld();
    }
}
