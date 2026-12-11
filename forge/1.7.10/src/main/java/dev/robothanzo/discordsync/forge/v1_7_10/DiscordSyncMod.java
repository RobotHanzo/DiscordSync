package dev.robothanzo.discordsync.forge.v1_7_10;

import dev.robothanzo.discordsync.forge.v1_7_10.command.DiscordForgeCommand;
import dev.robothanzo.discordsync.forge.v1_7_10.event.FmlEventHandler;
import dev.robothanzo.discordsync.forge.v1_7_10.event.ForgeEventHandler;
import dev.robothanzo.discordsync.forge.v1_7_10.integration.NeiChatLinks;
import dev.robothanzo.discordsync.forge.v1_7_10.platform.Forge1710Platform;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerAboutToStartEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import dev.robothanzo.discordsync.core.DiscordSyncCore;
import net.minecraftforge.common.MinecraftForge;

import java.nio.file.Path;

/**
 * DiscordSync for Forge 1.7.10. Server side only: clients do not need it (and are not asked to have it).
 *
 * <p>This class only translates Forge's lifecycle and events into calls on the platform-independent
 * {@link DiscordSyncCore}.
 */
@Mod(modid = DiscordSyncMod.MOD_ID, name = "DiscordSync", version = Tags.VERSION,
    acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.7.10]")
public class DiscordSyncMod {

    public static final String MOD_ID = "discordsync";

    private Path dataDirectory;
    private Forge1710Platform platform;
    private DiscordSyncCore core;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        dataDirectory = event.getModConfigurationDirectory().toPath().resolve("DiscordSync");
    }

    @Mod.EventHandler
    public void aboutToStart(FMLServerAboutToStartEvent event) {
        platform = new Forge1710Platform(event.getServer(), dataDirectory);
        core = new DiscordSyncCore(platform, Tags.VERSION);

        MinecraftForge.EVENT_BUS.register(new ForgeEventHandler(core, platform));
        FMLCommonHandler.instance().bus().register(new FmlEventHandler(core, platform));

        core.enable();
    }

    @Mod.EventHandler
    public void starting(FMLServerStartingEvent event) {
        event.registerServerCommand(new DiscordForgeCommand(core, platform));
    }

    @Mod.EventHandler
    public void started(FMLServerStartedEvent event) {
        core.onServerStarted();
        // After every mod has loaded: NEI registers its server handler during its own start-up.
        NeiChatLinks.install(core, platform);
    }

    /** Fired for a graceful stop only. A stop without this event is a crash, which the core relies on. */
    @Mod.EventHandler
    public void stopping(FMLServerStoppingEvent event) {
        core.onServerStopping();
    }

    @Mod.EventHandler
    public void stopped(FMLServerStoppedEvent event) {
        if (core != null) {
            core.onServerStopped();
        }
    }
}
