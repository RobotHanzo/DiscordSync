package io.github.robothanzo.discordsync.core.link;

import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.config.WhitelistMode;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.testsupport.FakePlatform;
import io.github.robothanzo.discordsync.core.testsupport.FakePlayer;
import io.github.robothanzo.discordsync.core.testsupport.MutableClock;
import io.github.robothanzo.discordsync.core.testsupport.RecordingLogger;
import io.github.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WhitelistPolicyTest {

    private static final String DISCORD = "111111111111111111";
    private static final String ROLE_VIP = "333333333333333333";
    private static final String GUILD = "444444444444444444";

    @TempDir
    Path dir;

    private TestConfig config;
    private DiscordGateway gateway;
    private LinkManager links;
    private WhitelistPolicy policy;
    private FakePlatform platform;
    private RecordingLogger log;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        gateway = mock(DiscordGateway.class);
        log = new RecordingLogger();
        LinkStore store = new LinkStore(dir.resolve("links.json"), log);
        store.load();
        links = new LinkManager(store, new MutableClock(), () -> 10);
        policy = new WhitelistPolicy(config, links, gateway, log);
        platform = new FakePlatform(dir);
    }

    private void link(FakePlayer player) {
        links.redeemFromDiscord(links.createMinecraftCode(player.uuid(), player.name()), DISCORD);
    }

    @Test
    void offModeLetsEveryoneIn() {
        FakePlayer stranger = platform.addPlayer("Stranger");

        assertThat(policy.evaluate(stranger).join().isAllowed()).isTrue();
    }

    @Test
    void linkedModeTurnsAwayUnlinkedPlayersWithTheirCode() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        FakePlayer stranger = platform.addPlayer("Stranger");

        WhitelistPolicy.Decision decision = policy.evaluate(stranger).join();

        assertThat(decision.isAllowed()).isFalse();
        String code = links.activeMinecraftCode(stranger.uuid()).get();
        assertThat(decision.kickMessage().toPlain()).contains("/link " + code).contains("link your Discord account");
    }

    @Test
    void theSameCodeIsShownOnEveryAttemptSoItCanBeUsedAfterAFailedJoin() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        FakePlayer stranger = platform.addPlayer("Stranger");

        String first = policy.evaluate(stranger).join().kickMessage().toPlain();
        String second = policy.evaluate(stranger).join().kickMessage().toPlain();

        assertThat(second).isEqualTo(first);
    }

    @Test
    void linkedModeAdmitsLinkedPlayersAndKeepsTheirNameFresh() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        FakePlayer steve = platform.addPlayer("Steve");
        link(steve);
        FakePlayer renamed = platform.addPlayer("SteveNew", steve.uuid());

        assertThat(policy.evaluate(renamed).join().isAllowed()).isTrue();
        assertThat(links.store().byUuid(steve.uuid()).get().name()).isEqualTo("SteveNew");
    }

    @Test
    void theWholeFlowWorksTurnedAwayThenLinkThenAdmitted() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        FakePlayer newcomer = platform.addPlayer("Newcomer");

        assertThat(policy.evaluate(newcomer).join().isAllowed()).isFalse();
        String code = links.activeMinecraftCode(newcomer.uuid()).get();
        assertThat(links.redeemFromDiscord(code, DISCORD).isSuccess()).isTrue();

        assertThat(policy.evaluate(newcomer).join().isAllowed()).isTrue();
    }

    @Test
    void opsAndNamedPlayersBypass() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        config.set(Options.BYPASS_PLAYERS, Arrays.asList("friend", "069a79f4-44e9-4726-a5be-fca90e38aaf5"));
        FakePlayer admin = platform.addPlayer("Admin").op(4);
        FakePlayer friend = platform.addPlayer("Friend");
        FakePlayer byUuid = platform.addPlayer("Whoever",
            java.util.UUID.fromString("069A79F4-44E9-4726-A5BE-FCA90E38AAF5"));

        assertThat(policy.evaluate(admin).join().isAllowed()).isTrue();
        assertThat(policy.evaluate(friend).join().isAllowed()).as("name match ignores case").isTrue();
        assertThat(policy.evaluate(byUuid).join().isAllowed()).as("uuid match ignores case").isTrue();
    }

    @Test
    void opBypassCanBeTurnedOff() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        config.set(Options.BYPASS_OPS, false);
        FakePlayer admin = platform.addPlayer("Admin").op(4);

        assertThat(policy.evaluate(admin).join().isAllowed()).isFalse();
    }

    @Test
    void disablingLinkingDisablesTheWhitelist() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.LINKED);
        config.set(Options.LINKING_ENABLED, false);

        assertThat(policy.evaluate(platform.addPlayer("Stranger")).join().isAllowed()).isTrue();
    }

    // ------------------------------------------------------------------ role mode

    private FakePlayer linkedVip() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.ROLE);
        config.set(Options.REQUIRED_ROLES, Collections.singletonList(ROLE_VIP));
        config.set(Options.GUILD_ID, GUILD);
        FakePlayer steve = platform.addPlayer("Steve");
        link(steve);
        return steve;
    }

    @Test
    void roleModeAdmitsMembersHoldingARequiredRole() {
        FakePlayer steve = linkedVip();
        Set<String> roles = new HashSet<String>(Arrays.asList("999999999999999999", ROLE_VIP));
        when(gateway.memberRoleIds(GUILD, DISCORD)).thenReturn(CompletableFuture.completedFuture(roles));

        assertThat(policy.evaluate(steve).join().isAllowed()).isTrue();
    }

    @Test
    void roleModeTurnsAwayMembersWithoutTheRole() {
        FakePlayer steve = linkedVip();
        when(gateway.memberRoleIds(GUILD, DISCORD)).thenReturn(
            CompletableFuture.completedFuture(Collections.singleton("999999999999999999")));

        WhitelistPolicy.Decision decision = policy.evaluate(steve).join();

        assertThat(decision.isAllowed()).isFalse();
        assertThat(decision.kickMessage().toPlain()).contains("required Discord roles");
    }

    @Test
    void roleModeStillRequiresALink() {
        linkedVip();
        FakePlayer stranger = platform.addPlayer("Stranger");

        assertThat(policy.evaluate(stranger).join().isAllowed()).isFalse();
        verify(gateway, never()).memberRoleIds(anyString(), anyString());
    }

    @Test
    void roleLookupFailureFailsOpenByDefault() {
        FakePlayer steve = linkedVip();
        CompletableFuture<Set<String>> failed = new CompletableFuture<Set<String>>();
        failed.completeExceptionally(new RuntimeException("Discord is down"));
        when(gateway.memberRoleIds(GUILD, DISCORD)).thenReturn(failed);

        assertThat(policy.evaluate(steve).join().isAllowed()).isTrue();
        assertThat(log.warnings).anyMatch(s -> s.contains("Discord is down") && s.contains("letting them in"));
    }

    @Test
    void roleLookupFailureCanFailClosed() {
        FakePlayer steve = linkedVip();
        config.set(Options.ROLE_FAIL_OPEN, false);
        CompletableFuture<Set<String>> failed = new CompletableFuture<Set<String>>();
        failed.completeExceptionally(new RuntimeException("Discord is down"));
        when(gateway.memberRoleIds(GUILD, DISCORD)).thenReturn(failed);

        WhitelistPolicy.Decision decision = policy.evaluate(steve).join();

        assertThat(decision.isAllowed()).isFalse();
        assertThat(decision.kickMessage().toPlain()).contains("Could not verify");
    }

    @Test
    void roleModeWithoutRolesOrGuildDegradesToLinkedMode() {
        config.set(Options.WHITELIST_MODE, WhitelistMode.ROLE);
        FakePlayer steve = platform.addPlayer("Steve");
        link(steve);

        assertThat(policy.evaluate(steve).join().isAllowed()).as("no required roles configured").isTrue();

        config.set(Options.REQUIRED_ROLES, Collections.singletonList(ROLE_VIP));
        assertThat(policy.evaluate(steve).join().isAllowed()).as("no guild id configured").isTrue();
        assertThat(log.warnings).anyMatch(s -> s.contains("discord.guild-id is not set"));
    }
}
