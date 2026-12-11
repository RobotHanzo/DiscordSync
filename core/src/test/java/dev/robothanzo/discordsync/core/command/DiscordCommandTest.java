package dev.robothanzo.discordsync.core.command;

import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.testsupport.CoreFixture;
import dev.robothanzo.discordsync.core.testsupport.FakeConsole;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.text.McText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordCommandTest {

    @TempDir
    Path dir;

    private CoreFixture fixture;
    private DiscordCommand command;
    private FakeConsole console;
    private FakePlayer player;
    private FakePlayer op;

    @BeforeEach
    void setUp() throws Exception {
        fixture = CoreFixture.create(dir).enableAndConnect();
        command = fixture.core.commands();
        console = new FakeConsole();
        player = fixture.platform.addPlayer("Steve");
        op = fixture.platform.addPlayer("Admin").op(4);
    }

    @AfterEach
    void tearDown() {
        fixture.close();
    }

    private static String[] args(String line) {
        return line.isEmpty() ? new String[0] : line.split(" ");
    }

    // ------------------------------------------------------------------ help

    @Test
    void noArgumentsShowsTheHelp() {
        command.execute(console, args(""));

        assertThat(console.receivedJoined()).contains("DiscordSync v1.2.3").contains("/discord help");
    }

    @Test
    void helpListsEveryCommandForAdmins() {
        command.execute(console, args("help"));

        String help = console.receivedJoined();
        for (String sub : new String[] {"help", "bugs", "link", "unlink", "whois", "status", "reload", "config",
            "update-icons"}) {
            assertThat(help).as(sub).contains("/discord " + sub);
        }
        assertThat(help).contains("[admin]");
    }

    @Test
    void helpHidesAdminCommandsFromNormalPlayers() {
        command.execute(player, args("help"));

        String help = player.receivedJoined();
        assertThat(help).contains("/discord help").contains("/discord bugs").contains("/discord link")
            .contains("/discord unlink");
        assertThat(help).doesNotContain("/discord reload").doesNotContain("/discord config")
            .doesNotContain("/discord status").doesNotContain("/discord whois");
        assertThat(help).contains("hidden");
    }

    @Test
    void helpLinesAreClickable() {
        command.execute(op, args("help"));

        boolean anyClickable = false;
        for (McText line : op.received) {
            anyClickable |= line.children().size() > 0 && line.children().get(0).clickAction() == McText.ClickAction.SUGGEST_COMMAND;
        }
        assertThat(anyClickable).isTrue();
    }

    @Test
    void questionMarkIsAnAliasForHelp() {
        command.execute(console, args("?"));

        assertThat(console.receivedJoined()).contains("DiscordSync v1.2.3");
    }

    // ------------------------------------------------------------------ bugs

    @Test
    void bugsSendsTheIssueTrackerLink() {
        command.execute(player, args("bugs"));

        assertThat(player.receivedJoined()).contains("https://github.com/RobotHanzo/DiscordSync/issues");
    }

    @Test
    void bugIsAnAliasForBugs() {
        command.execute(player, args("bug"));

        assertThat(player.receivedJoined()).contains("https://github.com/RobotHanzo/DiscordSync/issues");
    }

    @Test
    void theIssueLinkIsClickable() {
        command.execute(player, args("bugs"));

        McText link = null;
        for (McText line : player.received) {
            if (line.toPlain().startsWith("https://")) {
                link = line;
            }
        }
        assertThat(link).isNotNull();
        assertThat(link.clickAction()).isEqualTo(McText.ClickAction.OPEN_URL);
        assertThat(link.clickValue()).isEqualTo(DiscordSyncCore.ISSUES_URL);
    }

    @Test
    void bugsNeedsNoPermissionAndMentionsTheVersion() {
        command.execute(player, args("bugs"));

        assertThat(player.receivedJoined()).doesNotContain("permission").contains("v1.2.3");
    }

    @Test
    void theIssueTrackerUrlIsTheProjectsRepository() {
        assertThat(DiscordSyncCore.ISSUES_URL).isEqualTo("https://github.com/RobotHanzo/DiscordSync/issues");
        assertThat(DiscordSyncCore.ISSUES_URL).startsWith(DiscordSyncCore.HOMEPAGE_URL);
    }

    // ------------------------------------------------------------------ update-icons

    /** Revision 1 of a pack is installed and the list says revision 2 exists, ready to download. */
    private void anOlderIconPackIsInstalledAndANewerOneIsOnOffer() throws Exception {
        fixture.platform.items = new ItemSupport() {
            @Override
            public Optional<ItemSnapshot> heldItem(PlatformPlayer who) {
                return Optional.empty();
            }
        };
        fixture.core.configManager().set(Options.ASSETS_DOWNLOAD, "false");
        Path installed = Files.createDirectories(fixture.platform.dataDirectory().resolve("assets")).resolve("inventory-icons.zip");
        Files.write(installed, iconPack(1));
        byte[] newer = iconPack(2);
        fixture.http.serve(Options.ICON_PACK_LIST_URL,
            "{\"packs\":[{\"id\":\"example\",\"name\":\"Example pack\",\"minecraft\":\"1.0\",\"revision\":2,"
                + "\"url\":\"https://example.com/pack.zip\",\"size\":" + newer.length + "}]}");
        fixture.http.serve("https://example.com/pack.zip", newer);
    }

    private static byte[] iconPack(int revision) throws Exception {
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<String, byte[]>(
            new MemoryAssets().texture("discordsync:inventory/example/0", 16, 16, 0xFF123456).files);
        files.put("discordsync-pack.json", ("{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":" + revision + "}")
            .getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (java.util.Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static void awaitMessage(FakePlayer who, String text) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (!who.receivedJoined().contains(text) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(who.receivedJoined()).contains(text);
    }

    @Test
    void updateIconsShowsTheAdminWhatIsHappeningStepByStep() throws Exception {
        anOlderIconPackIsInstalledAndANewerOneIsOnOffer();

        command.execute(op, args("update-icons"));
        awaitMessage(op, "Inventory icons updated");

        List<String> lines = op.receivedTexts();
        assertThat(lines.get(0)).isEqualTo("Checking the inventory icon pack...");
        assertThat(lines.get(1)).startsWith("Downloading Example pack, revision 2 (");
        assertThat(lines).anyMatch(l -> l.startsWith("Downloading... 25% ("))
            .anyMatch(l -> l.startsWith("Downloading... 50% ("))
            .anyMatch(l -> l.startsWith("Downloading... 75% ("));
        assertThat(lines.indexOf("Download finished, checking it...")).isGreaterThan(1);
        assertThat(lines.indexOf("Installing it and reloading the item textures..."))
            .isGreaterThan(lines.indexOf("Download finished, checking it..."));
        assertThat(lines.get(lines.size() - 1)).startsWith("Inventory icons updated to Example pack, revision 2");
    }

    @Test
    void anUpdateAPlayerStartedIsAlsoLeftInTheServerLog() throws Exception {
        anOlderIconPackIsInstalledAndANewerOneIsOnOffer();

        command.execute(op, args("update-icons"));
        awaitMessage(op, "Inventory icons updated");

        assertThat(fixture.platform.log.infos).contains("Admin is updating the inventory icon pack.")
            .anyMatch(l -> l.startsWith("Inventory icons updated to Example pack, revision 2"));
    }

    @Test
    void anUpdateTheConsoleStartedIsNotLoggedAgainBecauseTheConsoleSawIt() throws Exception {
        anOlderIconPackIsInstalledAndANewerOneIsOnOffer();

        command.execute(console, args("update-icons"));
        long deadline = System.currentTimeMillis() + 5000;
        while (!console.receivedJoined().contains("Inventory icons updated") && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }

        assertThat(console.receivedJoined()).contains("Downloading Example pack").contains("Inventory icons updated");
        assertThat(fixture.platform.log.infos).noneMatch(l -> l.contains("is updating the inventory icon pack"))
            .noneMatch(l -> l.startsWith("Inventory icons updated"));
    }

    @Test
    void aFailedUpdateIsSaidToTheAdminAndLoggedAsAWarning() throws Exception {
        anOlderIconPackIsInstalledAndANewerOneIsOnOffer();
        fixture.http.resources.remove("https://example.com/pack.zip"); // the download answers 404

        command.execute(op, args("update-icons"));
        awaitMessage(op, "Inventory icon update failed");

        assertThat(op.receivedJoined()).contains("HTTP 404");
        assertThat(fixture.platform.log.warnings).anyMatch(l -> l.contains("Admin started failed")
            && l.contains("HTTP 404"));
    }

    // ------------------------------------------------------------------ permissions

    @Test
    void adminCommandsAreRefusedForNormalPlayers() {
        for (String sub : new String[] {"reload", "config", "status", "whois Steve", "update-icons", "download-icons"}) {
            FakePlayer p = fixture.platform.addPlayer("P" + sub.hashCode());
            command.execute(p, args(sub));

            assertThat(p.receivedJoined()).as(sub).contains("do not have permission");
        }
    }

    @Test
    void theAdminLevelIsConfigurable() {
        FakePlayer helper = fixture.platform.addPlayer("Helper").op(2);
        assertThat(command.isAdmin(helper)).as("default level is 3").isFalse();

        try {
            fixture.core.configManager().set(Options.ADMIN_OP_LEVEL, "2");
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        assertThat(command.isAdmin(helper)).isTrue();
        assertThat(command.isAdmin(player)).isFalse();
    }

    @Test
    void theConsoleAndOpsAreAdmins() {
        assertThat(command.isAdmin(console)).isTrue();
        assertThat(command.isAdmin(op)).isTrue();
        assertThat(command.isAdmin(player)).isFalse();
    }

    @Test
    void unknownSubcommandsPointToHelp() {
        command.execute(player, args("frobnicate"));

        assertThat(player.receivedJoined()).contains("Unknown subcommand 'frobnicate'").contains("/discord help");
    }

    // ------------------------------------------------------------------ link / unlink / whois

    @Test
    void linkGivesAPlayerACodeAndTheCodeWorksFromDiscord() {
        command.execute(player, args("link"));

        String shown = player.receivedJoined();
        String code = shown.replaceAll("(?s).*link code is ([A-Z0-9]{6}).*", "$1");
        assertThat(shown).contains("/link " + code);
        assertThat(fixture.core.links().redeemFromDiscord(code, "111111111111111111").isSuccess()).isTrue();
        assertThat(fixture.core.links().store().byUuid(player.uuid()).get().name()).isEqualTo("Steve");
    }

    @Test
    void linkWithACodeFromDiscordCompletesTheLink() {
        String code = fixture.core.links().createDiscordCode("111111111111111111");

        command.execute(player, args("link " + code));

        assertThat(player.receivedJoined()).contains("Linked!");
        assertThat(fixture.core.links().store().byDiscordId("111111111111111111")).isPresent();
    }

    @Test
    void linkWithAWrongCodeSaysSo() {
        command.execute(player, args("link WRONG1"));

        assertThat(player.receivedJoined()).contains("not valid");
    }

    @Test
    void linkIsForPlayersOnly() {
        command.execute(console, args("link"));

        assertThat(console.receivedJoined()).contains("Only players");
    }

    @Test
    void linkRespectsTheLinkingSwitch() throws Exception {
        fixture.core.configManager().set(Options.LINKING_ENABLED, "false");

        command.execute(player, args("link"));

        assertThat(player.receivedJoined()).contains("disabled");
    }

    @Test
    void anAlreadyLinkedPlayerIsToldInsteadOfGettingACode() {
        fixture.core.links().store().put(new LinkedAccount(player.uuid(), "Steve", "111111111111111111", 1L));

        command.execute(player, args("link"));

        assertThat(player.receivedJoined()).contains("already linked").doesNotContain("link code");
    }

    @Test
    void unlinkRemovesYourOwnLink() {
        fixture.core.links().store().put(new LinkedAccount(player.uuid(), "Steve", "111111111111111111", 1L));

        command.execute(player, args("unlink"));

        assertThat(player.receivedJoined()).contains("Unlinked Steve");
        assertThat(fixture.core.links().store().byUuid(player.uuid())).isEmpty();
    }

    @Test
    void anAdminCanUnlinkSomeoneElseButAPlayerCannot() {
        UUID alex = UUID.randomUUID();
        fixture.core.links().store().put(new LinkedAccount(alex, "Alex", "999999999999999999", 1L));

        command.execute(player, args("unlink Alex"));
        assertThat(player.receivedJoined()).contains("Only admins");
        assertThat(fixture.core.links().store().byUuid(alex)).isPresent();

        command.execute(op, args("unlink Alex"));
        assertThat(op.receivedJoined()).contains("Unlinked Alex");
        assertThat(fixture.core.links().store().byUuid(alex)).isEmpty();
    }

    @Test
    void whoisShowsTheLinkedDiscordId() {
        fixture.core.links().store().put(new LinkedAccount(UUID.randomUUID(), "Alex", "999999999999999999", 1L));

        command.execute(console, args("whois alex"));
        command.execute(console, args("whois Bob"));

        assertThat(console.receivedJoined()).contains("Alex is linked to Discord id 999999999999999999")
            .contains("Bob has not linked");
    }

    // ------------------------------------------------------------------ status

    @Test
    void statusSummarisesTheModsState() {
        command.execute(console, args("status"));

        String status = console.receivedJoined();
        assertThat(status).contains("1.2.3 on Fake 1.0").contains("Discord: not connected")
            .contains("Chat channel: not set").contains("Linked accounts: 0").contains("whitelist mode OFF");
    }

    @Test
    void statusShowsAConnectedBot() throws Exception {
        fixture.close();
        fixture = CoreFixture.createConfigured(dir.resolve("other")).enableAndConnect();
        fixture.chatChannel("555555555555555555");
        FakeConsole c = new FakeConsole();

        fixture.core.commands().execute(c, args("status"));

        assertThat(c.receivedJoined()).contains("connected as TestBot (42 ms)").contains("555555555555555555");
    }

    // ------------------------------------------------------------------ tab completion

    @Test
    void tabCompletionOffersOnlyWhatTheSenderMayUse() {
        List<String> forPlayer = command.complete(player, args(""));
        List<String> forConsole = command.complete(console, args(""));

        assertThat(forPlayer).containsExactly("help", "bugs", "link", "unlink");
        assertThat(forConsole).contains("reload", "config", "status", "whois");
    }

    @Test
    void tabCompletionFiltersByPrefix() {
        assertThat(command.complete(console, args("c"))).containsExactly("config");
        assertThat(command.complete(console, args("b"))).containsExactly("bugs");
        assertThat(command.complete(player, args("r"))).isEmpty();
    }

    @Test
    void tabCompletionSuggestsOnlinePlayerNamesForWhois() {
        fixture.platform.status = new dev.robothanzo.discordsync.core.platform.ServerStatus(2, 20,
            java.util.Arrays.asList("Steve", "Stella", "Alex"), 20, 10, "");

        assertThat(command.complete(console, args("whois st"))).containsExactlyInAnyOrder("Steve", "Stella");
    }

    @Test
    void tabCompletionNeverLeaksAdminSubcommandsToPlayers() {
        assertThat(command.complete(player, args("config "))).isEmpty();
        assertThat(command.complete(player, args("whois "))).isEmpty();
    }
}
