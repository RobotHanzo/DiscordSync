package dev.robothanzo.discordsync.core;

import dev.robothanzo.discordsync.core.config.EventType;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordException;
import dev.robothanzo.discordsync.core.discord.DiscordMessage;
import dev.robothanzo.discordsync.core.discord.SlashInvocation;
import dev.robothanzo.discordsync.core.platform.CrashReportSummary;
import dev.robothanzo.discordsync.core.platform.DisconnectInfo;
import dev.robothanzo.discordsync.core.testsupport.CoreFixture;
import dev.robothanzo.discordsync.core.testsupport.FakeConsole;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The whole mod on a fake platform and a scripted Discord: lifecycle, events, reload and shutdown. */
class DiscordSyncCoreTest {

    private static final String CHAT = "555555555555555555";
    private static final String WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/abc-DEF_123";

    @TempDir
    Path dir;

    private CoreFixture fixture;

    @AfterEach
    void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private CoreFixture connected() throws Exception {
        fixture = CoreFixture.createConfigured(dir).enableAndConnect();
        fixture.chatChannel(CHAT);
        return fixture;
    }

    /** Connecting happens on a background thread, so assertions about its side effects poll briefly. */
    private static void eventually(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.call()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("condition not met within 5 seconds");
    }

    // ------------------------------------------------------------------ startup

    @Test
    void createsTheConfigAndStaysDisconnectedWithoutAToken() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();

        eventually(() -> fixture.platform.log.anyContains("No Discord bot token"));
        assertThat(fixture.platform.dataDir.resolve("config.yml")).exists();
        assertThat(fixture.gateway.connectCalls.get()).isZero();
    }

    @Test
    void connectsWithTheTokenFromTheEnvironment() throws Exception {
        connected();

        assertThat(fixture.gateway.lastToken.get()).isEqualTo("test-token");
        assertThat(fixture.gateway.isConnected()).isTrue();
    }

    @Test
    void connectsWithTheTokenAndGuildFromTheConfigFile() throws Exception {
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data").resolve("config.yml"),
            "discord:\n  token: \"file-token\"\n  guild-id: \"444444444444444444\"\n".getBytes());
        fixture = CoreFixture.create(dir);
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);

        assertThat(fixture.gateway.lastToken.get()).isEqualTo("file-token");
        assertThat(fixture.gateway.lastGuild.get()).isEqualTo("444444444444444444");
    }

    @Test
    void registersSlashCommandsOnceReady() throws Exception {
        connected();

        assertThat(fixture.gateway.registered).isNotEmpty();
        assertThat(fixture.gateway.registered.get(0)).extracting("name").contains("list", "status", "link");
    }

    @Test
    void usesAWebhookFoundByTheBotForPlayerChat() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.webhookToReturn = Optional.of(WEBHOOK);
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);
        fixture.chatChannel(CHAT); // channel change also refreshes the webhook

        assertThat(fixture.core.bridge().webhookUrl()).isEqualTo(WEBHOOK);
    }

    @Test
    void showsServerStatusAsSoonAsTheBotIsReady() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.platform.status = new dev.robothanzo.discordsync.core.platform.ServerStatus(0, 20,
            Collections.<String>emptyList(), 20, 5, "");
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);

        assertThat(fixture.gateway.presences).isNotEmpty();
        assertThat(fixture.gateway.presences.get(0)).startsWith("IDLE|PLAYING|Server offline"); // still starting
    }

    @Test
    void presenceFollowsTheServerOnceItIsRunning() throws Exception {
        connected();
        fixture.core.onServerStarted();

        assertThat(fixture.gateway.presences).anyMatch(p -> p.equals("ONLINE|PLAYING|0/20 players online"));
    }

    // ------------------------------------------------------------------ failures

    @Test
    void aBadTokenIsReportedClearlyAndNotRetried() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.connectFailure = DiscordException.fatal("The Discord bot token is invalid.", null);
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);

        eventually(() -> fixture.platform.log.anyContains("token is invalid"));
        Thread.sleep(300); // a retry, if there were one, would show up as a second attempt
        assertThat(fixture.gateway.connectCalls.get()).as("fatal errors are never retried").isEqualTo(1);
        assertThat(fixture.platform.log.infos).noneMatch(i -> i.contains("Trying again"));
    }

    @Test
    void aTemporaryNetworkFailureIsLoggedAndRetried() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.connectFailure = new DiscordException("Timed out waiting for Discord");
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);

        eventually(() -> fixture.platform.log.infos.stream().anyMatch(i -> i.contains("Trying again in 60 seconds")));
        assertThat(fixture.platform.log.errors).anyMatch(e -> e.contains("Timed out"));
    }

    @Test
    void theServerKeepsWorkingWhileDiscordIsDown() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.connectFailure = new DiscordException("down");
        fixture.core.enable();
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerChat(steve, "hello");
        fixture.core.onPlayerJoin(steve);
        fixture.core.onServerStarted();
        fixture.core.onServerTick();

        assertThat(fixture.gateway.sent).isEmpty();
        assertThat(fixture.platform.log.errors).noneMatch(e -> e.contains("Exception"));
    }

    // ------------------------------------------------------------------ chat both ways

    @Test
    void minecraftChatGoesToDiscord() throws Exception {
        connected();
        fixture.core.configManager().set(Options.WEBHOOK_ENABLED, "false");
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerChat(steve, "hi everyone");

        assertThat(fixture.gateway.sentTexts()).contains("**Steve** » hi everyone");
        assertThat(fixture.gateway.sentChannels).contains(CHAT);
    }

    @Test
    void discordChatGoesToMinecraft() throws Exception {
        connected();

        fixture.gateway.listener.get().onMessage(new DiscordMessage(CHAT, "1", "Alex", "alex", false, false, false,
            "hello server", Collections.<DiscordMessage.Attachment>emptyList(), null));

        assertThat(fixture.platform.broadcastTexts()).containsExactly("[Discord] Alex: hello server");
    }

    @Test
    void aFailureRelayingOneMessageDoesNotBreakTheBridge() throws Exception {
        connected();
        DiscordMessage poison = null; // a null message makes the bridge throw

        fixture.gateway.listener.get().onMessage(poison);
        fixture.gateway.listener.get().onMessage(new DiscordMessage(CHAT, "1", "Alex", "alex", false, false, false,
            "still works", Collections.<DiscordMessage.Attachment>emptyList(), null));

        assertThat(fixture.platform.broadcastTexts()).containsExactly("[Discord] Alex: still works");
        assertThat(fixture.platform.log.errors).anyMatch(e -> e.contains("Failed to relay"));
    }

    @Test
    void slashCommandsAreHandled() throws Exception {
        connected();
        final String[] reply = new String[1];
        SlashInvocation.Responder responder = new SlashInvocation.Responder() {
            @Override
            public void defer(boolean ephemeral) {
            }

            @Override
            public void reply(dev.robothanzo.discordsync.core.discord.OutgoingMessage message, boolean ephemeral) {
                reply[0] = message.embed().title();
            }
        };

        fixture.gateway.listener.get().onCommand(new SlashInvocation("list", Collections.<String, String>emptyMap(), "1",
            "alex", Collections.<String>emptySet(), responder));

        assertThat(reply[0]).isEqualTo("Players online (0/20)");
    }

    // ------------------------------------------------------------------ player events

    @Test
    void joinsLeavesDeathsAndAdvancementsAreAnnounced() throws Exception {
        connected();
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerJoin(steve);
        fixture.core.onPlayerDeath(steve, "Steve was slain by Zombie");
        fixture.core.onPlayerAdvancement(steve, "Taking Inventory", "Press 'E'");
        fixture.core.onPlayerQuit(steve, DisconnectInfo.quit());

        assertThat(fixture.gateway.sentTexts()).containsExactly(
            ":inbox_tray: **Steve** joined the server",
            ":skull: Steve was slain by Zombie",
            ":trophy: **Steve** has made the advancement **Taking Inventory**",
            ":outbox_tray: **Steve** left the server");
    }

    @Test
    void playerTimeoutsAreAnnouncedDistinctlyFromNormalLeaves() throws Exception {
        connected();
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerQuit(steve, DisconnectInfo.classify("disconnect.timeout", "Timed out"));

        assertThat(fixture.gateway.sentTexts()).containsExactly(":hourglass: **Steve** timed out (lost connection)");
    }

    @Test
    void kicksIncludeTheReason() throws Exception {
        connected();
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerQuit(steve, DisconnectInfo.classify(null, "Flying is not enabled on this server"));

        assertThat(fixture.gateway.sentTexts())
            .containsExactly(":boot: **Steve** was kicked: Flying is not enabled on this server");
    }

    @Test
    void eventsCanBeSwitchedOffIndividually() throws Exception {
        connected();
        fixture.core.configManager().set(Options.eventEnabled(EventType.JOIN), "false");
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerJoin(steve);
        fixture.core.onPlayerDeath(steve, "Steve fell");

        assertThat(fixture.gateway.sentTexts()).containsExactly(":skull: Steve fell");
    }

    /** Puts revision 1 of a pack in place, as an admin who installed it earlier would have. */
    private void installIconPackRevisionOne() throws Exception {
        Path pack = Files.createDirectories(fixture.platform.dataDirectory().resolve("assets"))
            .resolve("inventory-icons.zip");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("discordsync-pack.json"));
            zip.write("{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":1}"
                .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Files.write(pack, bytes.toByteArray());
    }

    /** The pack list says that this revision of the pack is the newest. */
    private void iconPackListNowSays(int revision, String notes) {
        fixture.http.serve(Options.ICON_PACK_LIST_URL,
            "{\"packs\":[{\"id\":\"example\",\"name\":\"Example pack\",\"minecraft\":\"1.0\",\"revision\":"
                + revision + ",\"url\":\"https://example.com/pack.zip\",\"notes\":\"" + notes + "\"}]}");
    }

    @Test
    void anAdminIsToldOnceThatANewerIconPackCanBeInstalled() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();
        installIconPackRevisionOne();
        iconPackListNowSays(2, "Adds machines.");
        fixture.core.assets().checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);
        FakePlayer admin = fixture.platform.addPlayer("Admin").op(4);
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.onPlayerJoin(steve);
        fixture.core.onPlayerJoin(admin);
        fixture.core.onPlayerQuit(admin, DisconnectInfo.quit());
        fixture.core.onPlayerJoin(admin);

        assertThat(steve.receivedJoined()).as("only admins can act on it").doesNotContain("icon pack");
        assertThat(admin.receivedJoined()).contains("A newer inventory icon pack is available")
            .contains("Example pack, revision 2").contains("Adds machines.").contains("[Update now]");
        assertThat(admin.received).as("said once, however often they join").hasSize(1);
    }

    @Test
    void anAdminWhoIsOnlineIsToldTheMomentANewerIconPackIsFound() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();
        installIconPackRevisionOne();
        FakePlayer admin = fixture.platform.addPlayer("Admin").op(4);
        FakePlayer helper = fixture.platform.addPlayer("Helper").op(2);
        FakePlayer steve = fixture.platform.addPlayer("Steve");
        fixture.core.onPlayerJoin(admin);
        fixture.core.onPlayerJoin(helper);
        fixture.core.onPlayerJoin(steve);
        iconPackListNowSays(2, "Adds machines.");

        fixture.core.assets().checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);

        assertThat(admin.receivedJoined()).contains("A newer inventory icon pack is available")
            .contains("Example pack, revision 2").contains("[Update now]");
        assertThat(helper.received).as("below the admin level").isEmpty();
        assertThat(steve.received).isEmpty();

        fixture.core.assets().checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);
        fixture.core.onPlayerQuit(admin, DisconnectInfo.quit());
        fixture.core.onPlayerJoin(admin);
        assertThat(admin.received).as("the join afterwards does not repeat it").hasSize(1);
    }

    @Test
    void anAdminIsToldAgainWhenAStillNewerIconPackAppears() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();
        installIconPackRevisionOne();
        FakePlayer admin = fixture.platform.addPlayer("Admin").op(4);
        fixture.core.onPlayerJoin(admin);
        iconPackListNowSays(2, "");
        fixture.core.assets().checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);

        iconPackListNowSays(3, "");
        fixture.core.assets().checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);

        assertThat(admin.received).hasSize(2);
        assertThat(admin.receivedTexts().get(0)).contains("revision 2");
        assertThat(admin.receivedTexts().get(1)).contains("revision 3");
    }

    // ------------------------------------------------------------------ whitelist

    @Test
    void unlinkedPlayersAreKickedWithACodeAndNeverAnnounced() throws Exception {
        connected();
        fixture.core.configManager().set(Options.WHITELIST_MODE, "LINKED");
        FakePlayer stranger = fixture.platform.addPlayer("Stranger");

        fixture.core.onPlayerJoin(stranger);
        fixture.core.onPlayerQuit(stranger, DisconnectInfo.classify(null, "kicked"));

        assertThat(stranger.kickReason).isNotNull();
        assertThat(stranger.kickReason.toPlain()).contains("link your Discord account").contains("/link ");
        assertThat(fixture.gateway.sentTexts()).as("no join and no leave message for a turned-away player").isEmpty();
    }

    @Test
    void linkedPlayersAreWelcomedNormally() throws Exception {
        connected();
        fixture.core.configManager().set(Options.WHITELIST_MODE, "LINKED");
        FakePlayer steve = fixture.platform.addPlayer("Steve");
        fixture.core.links().redeemFromDiscord(fixture.core.links().createMinecraftCode(steve.uuid(), "Steve"),
            "111111111111111111");

        fixture.core.onPlayerJoin(steve);

        assertThat(steve.kickReason).isNull();
        assertThat(fixture.gateway.sentTexts()).containsExactly(":inbox_tray: **Steve** joined the server");
    }

    @Test
    void theFullLinkingJourneyFromKickToPlaying() throws Exception {
        connected();
        fixture.core.configManager().set(Options.WHITELIST_MODE, "LINKED");
        FakePlayer newcomer = fixture.platform.addPlayer("Newcomer");

        fixture.core.onPlayerJoin(newcomer);
        String code = newcomer.kickReason.toPlain().replaceAll("(?s).*/link ([A-Z0-9]{6}).*", "$1");
        assertThat(code).hasSize(6);
        // the player types /link <code> in Discord
        final String[] reply = new String[1];
        fixture.gateway.listener.get().onCommand(new SlashInvocation("link", Collections.singletonMap("code", code),
            "111111111111111111", "newcomer_dc", Collections.<String>emptySet(), new SlashInvocation.Responder() {
                @Override
                public void defer(boolean ephemeral) {
                }

                @Override
                public void reply(dev.robothanzo.discordsync.core.discord.OutgoingMessage m, boolean e) {
                    reply[0] = m.content();
                }
            }));
        assertThat(reply[0]).contains("Linked!");
        assertThat(newcomer.receivedJoined()).as("told in game too").contains("now linked");

        FakePlayer rejoined = fixture.platform.addPlayer("Newcomer", newcomer.uuid());
        rejoined.kickReason = null;
        fixture.core.onPlayerJoin(rejoined);

        assertThat(rejoined.kickReason).isNull();
        assertThat(fixture.gateway.sentTexts()).contains(":inbox_tray: **Newcomer** joined the server");
    }

    @Test
    void unlinkingKicksAnOnlinePlayerWhenTheWhitelistIsOn() throws Exception {
        connected();
        fixture.core.configManager().set(Options.WHITELIST_MODE, "LINKED");
        FakePlayer steve = fixture.platform.addPlayer("Steve");
        fixture.core.links().redeemFromDiscord(fixture.core.links().createMinecraftCode(steve.uuid(), "Steve"),
            "111111111111111111");

        fixture.core.links().unlinkDiscord("111111111111111111");

        assertThat(steve.kickReason).isNotNull();
    }

    @Test
    void theLinkedRoleIsGrantedAndRemoved() throws Exception {
        connected();
        fixture.core.configManager().set(Options.GUILD_ID, "444444444444444444");
        fixture.core.configManager().set(Options.LINKED_ROLE, "333333333333333333");
        FakePlayer steve = fixture.platform.addPlayer("Steve");

        fixture.core.links().redeemFromDiscord(fixture.core.links().createMinecraftCode(steve.uuid(), "Steve"),
            "111111111111111111");
        fixture.core.links().unlinkMinecraft(steve.uuid());

        assertThat(fixture.gateway.roleChanges).containsExactly("add:111111111111111111:333333333333333333",
            "remove:111111111111111111:333333333333333333");
    }

    // ------------------------------------------------------------------ server lifecycle & monitoring

    @Test
    void announcesStartupOnceDiscordIsReady() throws Exception {
        fixture = CoreFixture.createConfigured(dir).enableAndConnect();
        fixture.chatChannel(CHAT);

        fixture.core.onServerStarted();

        assertThat(fixture.gateway.sentTexts()).anyMatch(t -> t.startsWith(":white_check_mark: **Server started** in"));
    }

    @Test
    void anAnnouncementMadeBeforeDiscordConnectsIsDeliveredWhenItDoes() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.connectFailure = new DiscordException("not yet");
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);
        fixture.chatChannel(CHAT);
        fixture.core.onServerStarted(); // Discord is still down: queued
        assertThat(fixture.gateway.sentTexts()).isEmpty();

        fixture.gateway.connectFailure = null;
        fixture.core.restartDiscord().get(5, TimeUnit.SECONDS);

        assertThat(fixture.gateway.sentTexts()).anyMatch(t -> t.startsWith(":white_check_mark: **Server started**"));
    }

    @Test
    void aGracefulStopIsAnnouncedAndDiscordIsClosed() throws Exception {
        connected();
        fixture.core.onServerStarted();
        fixture.gateway.sent.clear();

        fixture.core.onServerStopping();
        fixture.core.onServerStopped();

        assertThat(fixture.gateway.sentTexts()).containsExactly(":octagonal_sign: **Server stopped**");
        assertThat(fixture.gateway.shutdownCalls.get()).isGreaterThan(0);
        assertThat(fixture.gateway.isConnected()).isFalse();
        assertThat(fixture.gateway.presences).anyMatch(p -> p.startsWith("DO_NOT_DISTURB|PLAYING|Server offline"));
    }

    @Test
    void aCrashIsDetectedAndReported() throws Exception {
        connected();
        fixture.platform.crashReport = Optional.of(new CrashReportSummary("crash-1.txt", "Exception in server tick loop",
            "java.lang.NullPointerException"));
        fixture.core.onServerStarted();
        fixture.gateway.sent.clear();

        fixture.core.onServerStopped(); // no onServerStopping: the server loop died

        assertThat(fixture.gateway.sentTexts()).hasSize(1);
        assertThat(fixture.gateway.sentTexts().get(0)).startsWith(":rotating_light: **Server crashed!**")
            .contains("Exception in server tick loop").contains("java.lang.NullPointerException");
        assertThat(fixture.platform.log.warnings).anyMatch(w -> w.contains("crash detected") || w.contains("Server crash detected"));
    }

    @Test
    void aCrashIsLoggedLocallyEvenWhenDiscordIsUnreachable() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.gateway.connectFailure = new DiscordException("down");
        fixture.core.enable();
        fixture.core.onServerStarted();

        fixture.core.onServerStopped();

        assertThat(fixture.platform.log.warnings).anyMatch(w -> w.contains("Server crash detected"));
    }

    @Test
    void aKilledPreviousRunIsReportedOnTheNextStart() throws Exception {
        // The previous run left its marker behind (kill -9 / power loss), and the channel is already configured.
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data").resolve(".running"), "started=1\n".getBytes());
        Files.write(dir.resolve("data").resolve("config.yml"),
            ("discord:\n  chat-channel-id: \"" + CHAT + "\"\n").getBytes());

        // enable() notices the marker before Discord is connected; the announcement waits and is flushed on ready
        fixture = CoreFixture.createConfigured(dir).enableAndConnect();

        assertThat(fixture.gateway.sentTexts()).containsExactly(
            ":warning: The server did not shut down cleanly last time (crash, kill or power loss).");
    }

    @Test
    void aFrozenServerIsReportedByTheWatchdogAndItsRecoveryToo() throws Exception {
        connected();
        fixture.core.onServerStarted();
        fixture.core.onServerTick();
        fixture.gateway.sent.clear();

        fixture.clock.advanceSeconds(90);
        fixture.core.monitor().checkWatchdog();
        fixture.core.onServerTick();

        assertThat(fixture.gateway.sentTexts()).hasSize(2);
        assertThat(fixture.gateway.sentTexts().get(0)).contains("Server is not responding").contains("90s");
        assertThat(fixture.gateway.sentTexts().get(1)).contains("Server recovered").contains("90s");
    }

    // ------------------------------------------------------------------ reload & config changes

    @Test
    void reloadRereadsTheFileAndRestartsDiscord() throws Exception {
        connected();
        int before = fixture.gateway.connectCalls.get();
        Files.write(dir.resolve("data").resolve("config.yml"),
            "discord:\n  chat-channel-id: \"777777777777777777\"\npresence:\n  text: \"new text\"\n".getBytes());

        DiscordSyncCore.ReloadOutcome outcome = fixture.core.reload();
        String discord = outcome.discord().get(5, TimeUnit.SECONDS);

        assertThat(outcome.config().isOk()).isTrue();
        assertThat(fixture.core.config().get(Options.CHAT_CHANNEL)).isEqualTo("777777777777777777");
        assertThat(fixture.gateway.connectCalls.get()).as("restarted exactly once").isEqualTo(before + 1);
        assertThat(discord).contains("Connected to Discord as TestBot");
    }

    @Test
    void aReloadWithABrokenFileChangesNothingAndDoesNotReconnect() throws Exception {
        connected();
        int before = fixture.gateway.connectCalls.get();
        Files.write(dir.resolve("data").resolve("config.yml"), "general:\n  admin-op-level: 99\n".getBytes());

        DiscordSyncCore.ReloadOutcome outcome = fixture.core.reload();

        assertThat(outcome.config().isOk()).isFalse();
        assertThat(outcome.config().problems()).anyMatch(p -> p.contains("admin-op-level"));
        assertThat(outcome.discord().get(1, TimeUnit.SECONDS)).contains("left as it was");
        assertThat(fixture.gateway.connectCalls.get()).isEqualTo(before);
        assertThat(fixture.gateway.isConnected()).isTrue();
    }

    @Test
    void changingTheTokenFromTheMenuReconnects() throws Exception {
        fixture = CoreFixture.create(dir);
        fixture.core.enable();
        assertThat(fixture.gateway.connectCalls.get()).isZero();

        fixture.core.configManager().set(Options.TOKEN, "brand-new-token");
        fixture.gateway.waitForConnects(1);

        assertThat(fixture.gateway.lastToken.get()).isEqualTo("brand-new-token");
    }

    @Test
    void removingTheTokenDisconnects() throws Exception {
        fixture = CoreFixture.create(dir);
        fixture.core.enable();
        fixture.core.configManager().set(Options.TOKEN, "tok");
        fixture.gateway.waitForConnects(1);
        int shutdownsBefore = fixture.gateway.shutdownCalls.get();

        fixture.core.configManager().set(Options.TOKEN, "");
        Thread.sleep(300);

        assertThat(fixture.gateway.shutdownCalls.get()).isGreaterThan(shutdownsBefore);
        assertThat(fixture.gateway.isConnected()).isFalse();
    }

    @Test
    void changingPresenceTextAppliesWithoutReconnecting() throws Exception {
        connected();
        fixture.core.onServerStarted();
        int connects = fixture.gateway.connectCalls.get();

        fixture.core.configManager().set(Options.PRESENCE_TEXT, "{online} of {max}!");

        assertThat(fixture.gateway.connectCalls.get()).isEqualTo(connects);
        assertThat(fixture.gateway.presences).anyMatch(p -> p.endsWith("|0 of 20!"));
    }

    @Test
    void changingSlashCommandSettingsReRegistersThem() throws Exception {
        connected();
        int registrations = fixture.gateway.registered.size();

        fixture.core.configManager().set(Options.CONSOLE_ENABLED, "true");
        fixture.gateway.waitForConnects(2); // console-enabled is a reconnect-level setting
        Thread.sleep(200);

        assertThat(fixture.gateway.registered.size()).isGreaterThan(registrations);
        assertThat(fixture.gateway.registered.get(fixture.gateway.registered.size() - 1)).extracting("name")
            .contains("console");
    }

    @Test
    void changingTheChatChannelRefreshesTheWebhook() throws Exception {
        fixture = CoreFixture.createConfigured(dir);
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);
        assertThat(fixture.core.bridge().webhookUrl()).isEmpty();

        fixture.gateway.webhookToReturn = Optional.of(WEBHOOK);
        fixture.chatChannel(CHAT);

        assertThat(fixture.core.bridge().webhookUrl()).isEqualTo(WEBHOOK);
    }

    @Test
    void theReloadCommandWorksFromTheConsole() throws Exception {
        connected();
        FakeConsole console = new FakeConsole();

        fixture.core.commands().execute(console, new String[] {"reload"});

        assertThat(console.receivedJoined()).contains("Reloading").contains("Configuration reloaded");
        long deadline = System.currentTimeMillis() + 5000;
        while (!console.receivedJoined().contains("Connected to Discord") && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertThat(console.receivedJoined()).contains("Connected to Discord as TestBot");
    }

    @Test
    void theEnvironmentTokenWinsOverTheFileAndIsNeverSavedToIt() throws Exception {
        fixture = CoreFixture.createConfigured(dir); // env token "test-token"
        Files.createDirectories(dir.resolve("data"));
        Files.write(dir.resolve("data").resolve("config.yml"), "discord:\n  token: \"file-token\"\n".getBytes());
        fixture.core.enable();
        fixture.gateway.waitForConnects(1);

        fixture.core.configManager().set(Options.PRESENCE_TEXT, "x"); // forces the file to be rewritten

        assertThat(fixture.gateway.lastToken.get()).isEqualTo("test-token");
        String file = new String(Files.readAllBytes(dir.resolve("data").resolve("config.yml")));
        assertThat(file).contains("file-token").doesNotContain("test-token");
    }

    // ------------------------------------------------------------------ shutdown

    @Test
    void disableIsIdempotentAndStopsEverything() throws Exception {
        connected();

        fixture.core.disable();
        fixture.core.disable();

        assertThat(fixture.gateway.isConnected()).isFalse();
    }

    @Test
    void enableTwiceDoesNotConnectTwice() throws Exception {
        connected();

        fixture.core.enable();
        Thread.sleep(200);

        assertThat(fixture.gateway.connectCalls.get()).isEqualTo(1);
    }
}
