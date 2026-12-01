package dev.robothanzo.discordsync.core.discord;

import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.link.LinkManager;
import dev.robothanzo.discordsync.core.link.LinkStore;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.monitor.CrashMarker;
import dev.robothanzo.discordsync.core.monitor.ServerMonitor;
import dev.robothanzo.discordsync.core.platform.CrashReportSummary;
import dev.robothanzo.discordsync.core.platform.ServerStatus;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.MutableClock;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SlashCommandsTest {

    private static final String USER = "111111111111111111";
    private static final String ADMIN_ROLE = "222222222222222222";

    /** Records every reply and defer. */
    private static final class Recorder implements SlashInvocation.Responder {
        final List<OutgoingMessage> replies = new ArrayList<OutgoingMessage>();
        final List<Boolean> ephemeral = new ArrayList<Boolean>();
        boolean deferred;

        @Override
        public void defer(boolean eph) {
            deferred = true;
        }

        @Override
        public void reply(OutgoingMessage message, boolean eph) {
            replies.add(message);
            ephemeral.add(eph);
        }

        String text() {
            OutgoingMessage m = replies.get(replies.size() - 1);
            return m.embed() != null ? m.embed().title() + "\n" + m.embed().description() : m.content();
        }
    }

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private LinkManager links;
    private SlashCommands commands;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        platform = new FakePlatform(dir);
        LinkStore store = new LinkStore(dir.resolve("links.json"), platform.log);
        store.load();
        links = new LinkManager(store, new MutableClock(), () -> 10);
        MutableClock clock = new MutableClock();
        ServerMonitor monitor = new ServerMonitor(platform, config, new ServerMonitor.Sink() {
            @Override public void started(long s) { }
            @Override public void stopped() { }
            @Override public void crashed(CrashReportSummary r) { }
            @Override public void uncleanPreviousShutdown() { }
            @Override public void hung(long s, String stack) { }
            @Override public void recovered(long s) { }
        }, new CrashMarker(dir.resolve(".running")), clock);
        monitor.serverStarting();
        clock.advanceSeconds(3700);
        commands = new SlashCommands(platform, config, links, monitor);
    }

    private Recorder run(String name, Set<String> roles, String... optionKv) {
        Recorder recorder = new Recorder();
        Map<String, String> options = new HashMap<String, String>();
        for (int i = 0; i < optionKv.length; i += 2) {
            options.put(optionKv[i], optionKv[i + 1]);
        }
        commands.handle(new SlashInvocation(name, options, USER, "alex_dc", roles, recorder));
        return recorder;
    }

    private Recorder run(String name, String... optionKv) {
        return run(name, Collections.<String>emptySet(), optionKv);
    }

    private static List<String> names(List<SlashCommandSpec> specs) {
        List<String> names = new ArrayList<String>();
        for (SlashCommandSpec spec : specs) {
            names.add(spec.name());
        }
        return names;
    }

    // ------------------------------------------------------------------ registration

    @Test
    void registersTheDefaultCommands() {
        assertThat(names(commands.specs())).containsExactly("list", "status", "link", "unlink", "whois");
    }

    @Test
    void consoleCommandIsOnlyRegisteredWhenEnabled() {
        config.set(Options.CONSOLE_ENABLED, true);

        assertThat(names(commands.specs())).contains("console");
        SlashCommandSpec console = commands.specs().get(commands.specs().size() - 1);
        assertThat(console.options()).hasSize(1);
        assertThat(console.options().get(0).isRequired()).isTrue();
    }

    @Test
    void linkingCommandsDisappearWhenLinkingIsOff() {
        config.set(Options.LINKING_ENABLED, false);

        assertThat(names(commands.specs())).containsExactly("list", "status");
    }

    @Test
    void noCommandsAtAllWhenSlashCommandsAreDisabled() {
        config.set(Options.SLASH_ENABLED, false);

        assertThat(commands.specs()).isEmpty();
    }

    @Test
    void allDescriptionsFitDiscordsLimits() {
        config.set(Options.CONSOLE_ENABLED, true);
        for (SlashCommandSpec spec : commands.specs()) {
            assertThat(spec.name()).matches("[a-z]{1,32}");
            assertThat(spec.description().length()).as(spec.name()).isBetween(1, 100);
            for (SlashCommandSpec.Option option : spec.options()) {
                assertThat(option.name()).matches("[a-z]{1,32}");
                assertThat(option.description().length()).as(spec.name() + "." + option.name()).isBetween(1, 100);
            }
        }
    }

    // ------------------------------------------------------------------ /list and /status

    @Test
    void listShowsWhoIsOnline() {
        platform.status = new ServerStatus(2, 20, Arrays.asList("Steve", "Alex_1"), 20, 10, "");

        Recorder r = run("list");

        assertThat(r.text()).contains("Players online (2/20)").contains("Steve").contains("Alex\\_1");
        assertThat(r.ephemeral.get(0)).isFalse();
    }

    @Test
    void listSaysSoWhenNobodyIsOnline() {
        assertThat(run("list").text()).contains("Players online (0/20)").contains("Nobody is online");
    }

    @Test
    void statusShowsPlayersTpsAndUptime() {
        platform.status = new ServerStatus(3, 20, Arrays.asList("A", "B", "C"), 19.9, 40.5, "Hello");

        OutgoingMessage.Embed embed = run("status").replies.get(0).embed();

        assertThat(embed.description()).isEqualTo("Hello");
        Map<String, String> fields = new HashMap<String, String>();
        for (String[] field : embed.fields()) {
            fields.put(field[0], field[1]);
        }
        assertThat(fields).containsEntry("Players", "3/20").containsEntry("TPS", "19.9")
            .containsEntry("Tick time", "40.5 ms").containsEntry("Uptime", "1h 1m")
            .containsEntry("Platform", "Fake 1.0");
        assertThat(embed.color()).as("healthy server is green").isEqualTo(0x57F287);
    }

    @Test
    void statusColorWarnsAboutLag() {
        platform.status = new ServerStatus(0, 20, Collections.<String>emptyList(), 16.0, 60, "");
        assertThat(run("status").replies.get(0).embed().color()).isEqualTo(0xFEE75C);

        platform.status = new ServerStatus(0, 20, Collections.<String>emptyList(), 8.0, 120, "");
        assertThat(run("status").replies.get(0).embed().color()).isEqualTo(0xED4245);
    }

    @Test
    void ephemeralRepliesFollowTheConfiguration() {
        config.set(Options.SLASH_EPHEMERAL, true);

        assertThat(run("list").ephemeral.get(0)).isTrue();
    }

    // ------------------------------------------------------------------ /link /unlink /whois

    @Test
    void linkWithoutACodeCreatesOneForTheGameAndKeepsItPrivate() {
        Recorder r = run("link");

        String code = r.replies.get(0).content().replaceAll(".*`([A-Z0-9]{6})`.*", "$1");
        assertThat(r.text()).contains("/discord link " + code).contains("10 minutes");
        assertThat(r.ephemeral.get(0)).as("codes are secret-ish: only the invoker sees them").isTrue();
        assertThat(links.redeemFromMinecraft(code, UUID.randomUUID(), "Steve").isSuccess()).isTrue();
    }

    @Test
    void linkWithACodeCompletesALinkStartedInGame() {
        UUID steve = UUID.randomUUID();
        String code = links.createMinecraftCode(steve, "Steve");

        Recorder r = run("link", "code", code);

        assertThat(r.text()).contains("Linked!").contains("Steve");
        assertThat(links.store().byDiscordId(USER).get().uuid()).isEqualTo(steve);
        assertThat(r.ephemeral.get(0)).isTrue();
    }

    @Test
    void aWrongCodeIsRejectedPolitely() {
        assertThat(run("link", "code", "NOPE12").text()).contains("not valid");
    }

    @Test
    void linkTellsAlreadyLinkedUsersInsteadOfMakingACode() {
        links.store().put(new LinkedAccount(UUID.randomUUID(), "Steve", USER, 1L));

        assertThat(run("link").text()).contains("already linked to **Steve**");
    }

    @Test
    void unlinkRemovesTheLink() {
        links.store().put(new LinkedAccount(UUID.randomUUID(), "Steve", USER, 1L));

        assertThat(run("unlink").text()).contains("Unlinked from **Steve**");
        assertThat(links.store().byDiscordId(USER)).isEmpty();
        assertThat(run("unlink").text()).contains("not linked");
    }

    @Test
    void whoisShowsYourOwnLinkWithoutAnyPermission() {
        links.store().put(new LinkedAccount(UUID.randomUUID(), "Steve", USER, 1L));

        assertThat(run("whois").text()).contains("**Steve**").contains("<@" + USER + ">");
        assertThat(run("whois", "user", USER).text()).contains("**Steve**");
    }

    @Test
    void whoisAboutOthersNeedsTheAdminRole() {
        links.store().put(new LinkedAccount(UUID.randomUUID(), "Alex", "999999999999999999", 1L));

        assertThat(run("whois", "player", "Alex").text()).contains("Only server admins");
        assertThat(run("whois", "user", "999999999999999999").text()).contains("Only server admins");
    }

    @Test
    void adminsCanLookPeopleUpByPlayerOrByDiscordUser() {
        config.set(Options.ADMIN_ROLES, Collections.singletonList(ADMIN_ROLE));
        links.store().put(new LinkedAccount(UUID.randomUUID(), "Alex", "999999999999999999", 1L));
        Set<String> admin = Collections.singleton(ADMIN_ROLE);

        assertThat(run("whois", admin, "player", "alex").text()).contains("**Alex**");
        assertThat(run("whois", admin, "user", "999999999999999999").text()).contains("**Alex**");
        assertThat(run("whois", admin, "player", "nobody").text()).contains("No linked account");
    }

    // ------------------------------------------------------------------ /console

    @Test
    void consoleIsRefusedWhileDisabled() {
        config.set(Options.ADMIN_ROLES, Collections.singletonList(ADMIN_ROLE));

        Recorder r = run("console", Collections.singleton(ADMIN_ROLE), "command", "list");

        assertThat(r.text()).contains("not allowed");
        assertThat(platform.consoleCommands).isEmpty();
    }

    @Test
    void consoleIsRefusedWithoutTheRightRole() {
        config.set(Options.CONSOLE_ENABLED, true);
        config.set(Options.CONSOLE_ROLES, Collections.singletonList(ADMIN_ROLE));

        Recorder r = run("console", new HashSet<String>(Arrays.asList("333333333333333333")), "command", "stop");

        assertThat(r.text()).contains("not allowed");
        assertThat(platform.consoleCommands).isEmpty();
    }

    @Test
    void consoleRunsTheCommandAndReturnsItsOutputPrivately() {
        config.set(Options.CONSOLE_ENABLED, true);
        config.set(Options.CONSOLE_ROLES, Collections.singletonList(ADMIN_ROLE));
        platform.consoleOutput = Arrays.asList("There are 0/20 players online:", "§aall good");

        Recorder r = run("console", Collections.singleton(ADMIN_ROLE), "command", "  list ");

        assertThat(platform.consoleCommands).containsExactly("list");
        assertThat(r.deferred).isTrue();
        assertThat(r.text()).isEqualTo("```\nThere are 0/20 players online:\nall good\n```");
        assertThat(r.ephemeral.get(0)).isTrue();
        assertThat(platform.log.infos).anyMatch(s -> s.contains("alex_dc") && s.contains("ran console command: list"));
    }

    @Test
    void consoleFallsBackToTheAdminRolesWhenNoSpecificRolesAreSet() {
        config.set(Options.CONSOLE_ENABLED, true);
        config.set(Options.ADMIN_ROLES, Collections.singletonList(ADMIN_ROLE));

        run("console", Collections.singleton(ADMIN_ROLE), "command", "list");

        assertThat(platform.consoleCommands).containsExactly("list");
    }

    @Test
    void consoleOutputCannotBreakOutOfItsCodeBlockOrExceedTheLimit() {
        config.set(Options.CONSOLE_ENABLED, true);
        config.set(Options.ADMIN_ROLES, Collections.singletonList(ADMIN_ROLE));
        StringBuilder sb = new StringBuilder("```@everyone```");
        for (int i = 0; i < 400; i++) {
            sb.append("line ").append(i).append('\n');
        }
        platform.consoleOutput = Collections.singletonList(sb.toString());

        String text = run("console", Collections.singleton(ADMIN_ROLE), "command", "x").text();

        assertThat(text).startsWith("```\n'''@everyone'''").endsWith("\n```");
        assertThat(text.length()).isLessThanOrEqualTo(2000);
    }

    @Test
    void anEmptyConsoleOutputIsExplained() {
        config.set(Options.CONSOLE_ENABLED, true);
        config.set(Options.ADMIN_ROLES, Collections.singletonList(ADMIN_ROLE));
        platform.consoleOutput = Collections.emptyList();

        assertThat(run("console", Collections.singleton(ADMIN_ROLE), "command", "x").text())
            .contains("no output");
    }

    @Test
    void unknownCommandsAreHandledGracefully() {
        assertThat(run("nope").text()).contains("Unknown command");
    }
}
