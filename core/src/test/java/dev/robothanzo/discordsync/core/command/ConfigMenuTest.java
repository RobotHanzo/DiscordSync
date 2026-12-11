package dev.robothanzo.discordsync.core.command;

import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.config.ConfigManager;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.config.WhitelistMode;
import dev.robothanzo.discordsync.core.testsupport.FakeConsole;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import dev.robothanzo.discordsync.core.text.McText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigMenuTest {

    @TempDir
    Path dir;

    private ConfigManager manager;
    private ConfigMenu menu;
    private FakeConsole console;
    private AssetManager assets;

    @BeforeEach
    void setUp() {
        manager = new ConfigManager(dir.resolve("config.yml"), "test", new RecordingLogger(),
            Collections.<String, String>emptyMap());
        manager.load();
        menu = new ConfigMenu(manager);
        console = new FakeConsole();
    }

    @AfterEach
    void tearDown() {
        if (assets != null) {
            assets.shutdown();
        }
    }

    private void run(String line) {
        console.received.clear();
        menu.handle(console, line.isEmpty() ? new String[0] : line.split(" "));
    }

    /** Every click action in everything the console just received. */
    private List<McText> allNodes() {
        List<McText> out = new ArrayList<McText>();
        for (McText line : console.received) {
            collect(line, out);
        }
        return out;
    }

    private static void collect(McText node, List<McText> out) {
        out.add(node);
        if (node.hover() != null) {
            collect(node.hover(), out);
        }
        for (McText child : node.children()) {
            collect(child, out);
        }
    }

    private List<String> clickCommands() {
        List<String> commands = new ArrayList<String>();
        for (McText node : allNodes()) {
            if (node.clickAction() != null) {
                commands.add(node.clickAction() + ":" + node.clickValue());
            }
        }
        return commands;
    }

    // ------------------------------------------------------------------ pages

    @Test
    void mainMenuListsEverySectionAsAClickableEntry() {
        run("");

        String text = console.receivedJoined();
        for (String section : Options.sections()) {
            assertThat(text).contains(Options.sectionTitle(section));
            assertThat(clickCommands()).contains("RUN_COMMAND:/discord config " + section);
        }
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord reload");
    }

    @Test
    void mainMenuShowsASetupChecklist() {
        run("");
        assertThat(console.receivedJoined()).contains("✘ Bot token is not set").contains("✘ Chat channel is not set");

        try {
            manager.set(Options.TOKEN, "abc");
            manager.set(Options.CHAT_CHANNEL, "123456789012345678");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        run("");
        assertThat(console.receivedJoined()).contains("✔ Bot token is set").contains("✔ Chat channel is set");
    }

    @Test
    void sectionPagesListTheirOptions() {
        run("presence");

        String text = console.receivedJoined();
        assertThat(text).contains("Bot status").contains("text:").contains("interval-seconds:").contains("30");
    }

    @Test
    void assetsMenuOffersTheInventoryIconUpdateCommand() {
        run("assets");

        assertThat(console.receivedJoined()).contains("inventory-icons-url").contains("[Update inventory icons]");
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord update-icons");
    }

    /** A menu that knows which icon pack is installed (revision 1 or 2 of "Example pack", or none) and what is on offer. */
    private void menuWithIconPack(int installedRevision, int offeredRevision) throws Exception {
        if (installedRevision > 0) {
            Path pack = Files.createDirectories(dir.resolve("assets")).resolve("inventory-icons.zip");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("discordsync-pack.json"));
                zip.write(("{\"id\":\"example\",\"name\":\"Example pack\",\"revision\":" + installedRevision + "}")
                    .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            Files.write(pack, bytes.toByteArray());
        }
        FakeHttp http = new FakeHttp().serve(Options.ICON_PACK_LIST_URL,
            "{\"packs\":[{\"id\":\"example\",\"name\":\"Example pack\",\"minecraft\":\"1.0\",\"revision\":"
                + offeredRevision + ",\"url\":\"https://example.com/pack.zip\"}]}");
        assets = new AssetManager(new FakePlatform(dir), manager::get, http);
        assets.checkInventoryIconUpdate().get(5, TimeUnit.SECONDS);
        menu = new ConfigMenu(manager, assets);
    }

    @Test
    void assetsMenuOffersToInstallTheIconPackWhenThereIsNone() throws Exception {
        menuWithIconPack(0, 2);

        run("assets");

        assertThat(console.receivedJoined()).contains("Inventory icons:").contains("not installed")
            .contains("[Install inventory icons]");
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord update-icons");
    }

    @Test
    void assetsMenuShowsTheInstalledPackAndOffersACheck() throws Exception {
        menuWithIconPack(2, 2);

        run("assets");

        assertThat(console.receivedJoined()).contains("Example pack, revision 2").contains("[Check for icon updates]")
            .doesNotContain("is available");
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord update-icons");
    }

    @Test
    void assetsMenuRecommendsANewerIconPackRevision() throws Exception {
        menuWithIconPack(1, 2);

        run("assets");

        assertThat(console.receivedJoined()).contains("Example pack, revision 1")
            .contains("revision 2 is available").contains("[Update inventory icons to revision 2]");
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord update-icons");
    }

    @Test
    void booleansAreOneClickButtons() {
        run("presence");

        assertThat(clickCommands()).contains("RUN_COMMAND:/discord config set presence.enabled false");
        assertThat(console.receivedJoined()).contains("[true]").contains("[false]");
    }

    @Test
    void enumsOfferOneButtonPerValue() {
        run("linking");

        assertThat(clickCommands()).contains("RUN_COMMAND:/discord config set linking.whitelist-mode LINKED",
            "RUN_COMMAND:/discord config set linking.whitelist-mode ROLE");
        assertThat(clickCommands()).as("the current value is not a button")
            .doesNotContain("RUN_COMMAND:/discord config set linking.whitelist-mode OFF");
    }

    @Test
    void textOptionsPrefillTheChatBoxForEditing() {
        run("presence");

        assertThat(clickCommands()).contains("SUGGEST_COMMAND:/discord config set presence.text {online}/{max} players online");
    }

    @Test
    void listOptionsGetAnAddButton() {
        run("discord");

        assertThat(clickCommands()).contains("SUGGEST_COMMAND:/discord config add discord.admin-role-ids ");
    }

    @Test
    void optionNamesShowTheirDescriptionOnHover() {
        run("chat");

        boolean found = false;
        for (McText node : allNodes()) {
            if (node.toPlain().contains("Relay in-game chat to Discord")) {
                found = true;
            }
        }
        assertThat(found).as("hover text with the description").isTrue();
    }

    @Test
    void secretsAreNeverShownInTheMenu() throws Exception {
        manager.set(Options.TOKEN, "super-secret-token-value");
        manager.set(Options.WEBHOOK_URL, "https://discord.com/api/webhooks/123456789012345678/sekrit");

        run("discord");
        String discord = console.receivedJoined() + hoverText();
        run("webhook");
        String webhook = console.receivedJoined() + hoverText();

        assertThat(discord).doesNotContain("super-secret-token-value").contains("24 chars");
        assertThat(webhook).doesNotContain("sekrit");
        assertThat(clickCommands()).as("and not prefilled into the chat box").noneMatch(c -> c.contains("sekrit"));
    }

    private String hoverText() {
        StringBuilder sb = new StringBuilder();
        for (McText node : allNodes()) {
            sb.append(node.toPlain());
        }
        return sb.toString();
    }

    @Test
    void longSectionsArePaginated() {
        run("events");
        assertThat(console.receivedJoined()).contains("page 1/").contains("[Next ›]");
        assertThat(clickCommands()).contains("RUN_COMMAND:/discord config events 2");

        run("events 2");
        assertThat(console.receivedJoined()).contains("page 2/").contains("[‹ Prev]");
    }

    @Test
    void nestedSettingsShowTheirParentKeySoSharedNamesCanBeTold() {
        run("events 2");

        // "enabled" and "message" exist once per event, so each row has to say which event it belongs to.
        String text = console.receivedJoined();
        assertThat(text).containsPattern("[a-z-]+\\.message:").containsPattern("[a-z-]+\\.enabled:");
        assertThat(text).doesNotContainPattern("(^|\\s)(message|enabled):");
        assertThat(text).contains("timeout.message:").contains("kick.enabled:");

        // Top-level settings keep their bare name.
        run("events");
        assertThat(console.receivedJoined()).contains(" style:");
    }

    @Test
    void everyEventRowNamesItsEvent() {
        int rows = 0;
        int pages = (Options.inSection("events").size() + 5) / 6;
        for (int page = 1; page <= pages; page++) {
            run("events " + page);
            for (McText line : console.received) {
                String plain = line.toPlain();
                if (plain.contains("message:") || plain.contains("enabled:")) {
                    rows++;
                    assertThat(plain).as(plain).matches("(?s) ?[a-z-]+\\.(message|enabled):.*");
                }
            }
        }
        assertThat(rows).as("every per-event row was checked").isEqualTo(Options.inSection("events").size() - 1);
    }

    @Test
    void pageNumbersAreClamped() {
        run("events 999");
        assertThat(console.receivedJoined()).containsPattern("page \\d+/\\d+");
        run("events -4");
        assertThat(console.receivedJoined()).contains("page 1/");
        run("events abc");
        assertThat(console.receivedJoined()).contains("page 1/");
    }

    @Test
    void everySectionPageRendersWithoutErrors() {
        for (String section : Options.sections()) {
            run(section);
            assertThat(console.received).as(section).isNotEmpty();
            assertThat(console.receivedJoined()).as(section).doesNotContain("Unknown");
        }
    }

    // ------------------------------------------------------------------ editing

    @Test
    void setAppliesImmediatelyAndRedisplaysTheSection() {
        run("set presence.text Hello {online} players");

        assertThat(manager.get().get(Options.PRESENCE_TEXT)).isEqualTo("Hello {online} players");
        assertThat(console.receivedJoined()).contains("✔ presence.text = Hello {online} players")
            .contains("saved and applied").contains("Bot status");
    }

    @Test
    void setKeepsSpacesInTheValue() {
        run("set chat.discord-format &9[D] {author}: {message}");

        assertThat(manager.get().get(Options.DISCORD_FORMAT)).isEqualTo("&9[D] {author}: {message}");
    }

    @Test
    void settingEnumsAndBooleansByClickCommand() {
        run("set linking.whitelist-mode linked");
        run("set presence.enabled false");

        assertThat(manager.get().get(Options.WHITELIST_MODE)).isEqualTo(WhitelistMode.LINKED);
        assertThat(manager.get().get(Options.PRESENCE_ENABLED)).isFalse();
    }

    @Test
    void invalidValuesAreRejectedWithAnExplanation() {
        run("set general.admin-op-level 11");

        assertThat(console.receivedJoined()).contains("✘").contains("between 0 and 4");
        assertThat(manager.get().get(Options.ADMIN_OP_LEVEL)).isEqualTo(3);
    }

    @Test
    void unknownSettingsAreRejectedHelpfully() {
        run("set nonsense.key 1");

        assertThat(console.receivedJoined()).contains("Unknown setting 'nonsense.key'");
    }

    @Test
    void missingArgumentsExplainTheUsage() {
        run("set");
        assertThat(console.receivedJoined()).contains("Which setting?");

        run("set presence.text");
        assertThat(console.receivedJoined()).contains("Usage:").contains("presence.text");
    }

    @Test
    void getShowsTheCurrentValue() {
        run("get chat.max-length");

        assertThat(console.receivedJoined()).contains("chat.max-length = 500");
    }

    @Test
    void settingPathsAreCaseInsensitive() {
        run("get CHAT.Max-Length");

        assertThat(console.receivedJoined()).contains("chat.max-length = 500");
    }

    @Test
    void resetRestoresTheDefault() throws Exception {
        manager.set(Options.MAX_LENGTH, "77");

        run("reset chat.max-length");

        assertThat(manager.get().get(Options.MAX_LENGTH)).isEqualTo(500);
        assertThat(console.receivedJoined()).contains("chat.max-length = 500");
    }

    @Test
    void listsCanBeEditedWithAddAndRemove() {
        run("add discord.admin-role-ids 123456789012345678");
        run("add discord.admin-role-ids 876543210987654321, 123456789012345678");
        assertThat(manager.get().get(Options.ADMIN_ROLES)).containsExactly("123456789012345678", "876543210987654321");

        run("remove discord.admin-role-ids 123456789012345678");
        assertThat(manager.get().get(Options.ADMIN_ROLES)).containsExactly("876543210987654321");
    }

    @Test
    void listEntriesAreValidated() {
        run("add discord.admin-role-ids not-an-id");

        assertThat(console.receivedJoined()).contains("✘").contains("not-an-id");
        assertThat(manager.get().get(Options.ADMIN_ROLES)).isEmpty();
    }

    @Test
    void addAndRemoveRefuseNonListSettings() {
        run("add chat.max-length 5");

        assertThat(console.receivedJoined()).contains("not a list");
    }

    @Test
    void anEnvironmentOverrideIsFlaggedInTheMenu() {
        manager = new ConfigManager(dir.resolve("env.yml"), "test", new RecordingLogger(),
            Collections.singletonMap(ConfigManager.TOKEN_ENV, "from-env"));
        manager.load();
        menu = new ConfigMenu(manager);

        run("discord");

        assertThat(console.receivedJoined()).contains("set by environment variable");

        run("set discord.token other");
        assertThat(console.receivedJoined()).contains("an environment variable overrides this value");
    }

    @Test
    void helpExplainsTheCommands() {
        run("help");

        assertThat(console.receivedJoined()).contains("config set <setting> <value>").contains("config reset");
    }

    @Test
    void unknownSectionsAreReportedNotIgnored() {
        run("bananas");

        assertThat(console.receivedJoined()).contains("Unknown section or action 'bananas'");
    }

    // ------------------------------------------------------------------ tab completion

    @Test
    void completesActionsSectionsPathsAndValues() {
        assertThat(menu.complete(new String[] {"s"})).contains("set");
        assertThat(menu.complete(new String[] {"pres"})).contains("presence");
        assertThat(menu.complete(new String[] {"set", "linking.wh"})).containsExactly("linking.whitelist-mode");
        assertThat(menu.complete(new String[] {"set", "linking.whitelist-mode", ""}))
            .containsExactly("OFF", "LINKED", "ROLE");
        assertThat(menu.complete(new String[] {"set", "presence.enabled", "t"})).containsExactly("true");
        assertThat(menu.complete(new String[] {"add", "discord.a"})).containsExactly("discord.admin-role-ids");
        assertThat(menu.complete(new String[] {"add", "chat."})).as("only list settings can be added to").isEmpty();
    }
}
