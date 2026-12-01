package io.github.robothanzo.discordsync.core.link;

import io.github.robothanzo.discordsync.core.testsupport.MutableClock;
import io.github.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LinkManagerTest {

    private static final String DISCORD_A = "111111111111111111";
    private static final String DISCORD_B = "222222222222222222";

    @TempDir
    Path dir;

    private MutableClock clock;
    private LinkManager links;
    private final UUID steve = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private final UUID alex = UUID.fromString("853c80ef-3c37-49fd-aa49-938b674adae6");
    private final List<String> events = new ArrayList<String>();

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        LinkStore store = new LinkStore(dir.resolve("links.json"), new RecordingLogger());
        store.load();
        links = new LinkManager(store, clock, () -> 10);
        links.setListener(new LinkManager.Listener() {
            @Override
            public void onLinked(LinkedAccount account) {
                events.add("linked:" + account.name());
            }

            @Override
            public void onUnlinked(LinkedAccount account) {
                events.add("unlinked:" + account.name());
            }
        });
    }

    @Test
    void codesAreSixReadableCharactersWithoutLookAlikes() {
        for (int i = 0; i < 200; i++) {
            String code = links.createDiscordCode("1000000000000000" + i);
            assertThat(code).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{6}");
        }
    }

    @Test
    void linkingFromMinecraftThenRedeemingInDiscord() {
        String code = links.createMinecraftCode(steve, "Steve");

        LinkResult result = links.redeemFromDiscord(code, DISCORD_A);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.account().uuid()).isEqualTo(steve);
        assertThat(result.account().discordId()).isEqualTo(DISCORD_A);
        assertThat(links.store().byUuid(steve)).isPresent();
        assertThat(events).containsExactly("linked:Steve");
    }

    @Test
    void linkingFromDiscordThenRedeemingInMinecraft() {
        String code = links.createDiscordCode(DISCORD_A);

        LinkResult result = links.redeemFromMinecraft(code, steve, "Steve");

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.account().discordId()).isEqualTo(DISCORD_A);
        assertThat(links.store().byDiscordId(DISCORD_A).get().name()).isEqualTo("Steve");
    }

    @Test
    void codesAreSingleUse() {
        String code = links.createMinecraftCode(steve, "Steve");
        links.redeemFromDiscord(code, DISCORD_A);

        assertThat(links.redeemFromDiscord(code, DISCORD_B).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
    }

    @Test
    void aCodeMadeInGameCannotBeRedeemedInGameAndViceVersa() {
        String mcCode = links.createMinecraftCode(steve, "Steve");
        String dcCode = links.createDiscordCode(DISCORD_A);

        assertThat(links.redeemFromMinecraft(mcCode, alex, "Alex").status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        assertThat(links.redeemFromDiscord(dcCode, DISCORD_B).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        // and both codes still work from the right side
        assertThat(links.redeemFromDiscord(mcCode, DISCORD_A).isSuccess()).isTrue();
        assertThat(links.redeemFromMinecraft(dcCode, alex, "Alex").status())
            .as("DISCORD_A is taken by Steve now").isEqualTo(LinkResult.Status.DISCORD_ALREADY_LINKED);
    }

    @Test
    void codesExpire() {
        String code = links.createMinecraftCode(steve, "Steve");

        clock.advanceMinutes(9);
        assertThat(links.activeMinecraftCode(steve)).contains(code);
        clock.advanceMinutes(2);

        assertThat(links.activeMinecraftCode(steve)).isEmpty();
        assertThat(links.redeemFromDiscord(code, DISCORD_A).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
    }

    @Test
    void askingForANewCodeInvalidatesTheOldOne() {
        String first = links.createMinecraftCode(steve, "Steve");
        String second = links.createMinecraftCode(steve, "Steve");

        assertThat(first).isNotEqualTo(second);
        assertThat(links.redeemFromDiscord(first, DISCORD_A).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        assertThat(links.redeemFromDiscord(second, DISCORD_A).isSuccess()).isTrue();
    }

    @Test
    void anActiveCodeIsReusedForRepeatedLoginAttempts() {
        String code = links.createMinecraftCode(steve, "Steve");

        assertThat(links.activeMinecraftCode(steve)).contains(code);
        assertThat(links.activeMinecraftCode(alex)).isEmpty();
    }

    @Test
    void codeInputIsForgivingAboutCaseSpacesAndDashes() {
        String code = links.createMinecraftCode(steve, "Steve");
        String sloppy = " " + code.substring(0, 3).toLowerCase() + "-" + code.substring(3).toLowerCase() + " ";

        assertThat(links.redeemFromDiscord(sloppy, DISCORD_A).isSuccess()).isTrue();
    }

    @Test
    void aMinecraftAccountCannotBeLinkedTwice() {
        links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_A);

        LinkResult result = links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_B);

        assertThat(result.status()).isEqualTo(LinkResult.Status.MINECRAFT_ALREADY_LINKED);
        assertThat(links.store().byUuid(steve).get().discordId()).isEqualTo(DISCORD_A);
    }

    @Test
    void aDiscordAccountCannotBeLinkedTwice() {
        links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_A);

        LinkResult result = links.redeemFromDiscord(links.createMinecraftCode(alex, "Alex"), DISCORD_A);

        assertThat(result.status()).isEqualTo(LinkResult.Status.DISCORD_ALREADY_LINKED);
    }

    @Test
    void relinkingTheSamePairIsHarmless() {
        links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_A);

        LinkResult again = links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_A);

        assertThat(again.isSuccess()).isTrue();
        assertThat(links.store().size()).isEqualTo(1);
    }

    @Test
    void guessingWrongCodesIsThrottled() {
        links.createMinecraftCode(steve, "Steve"); // a real code exists, the attacker has to guess it
        for (int i = 0; i < 5; i++) {
            assertThat(links.redeemFromDiscord("AAAAA" + i, DISCORD_B).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        }

        assertThat(links.redeemFromDiscord("AAAAAA", DISCORD_B).status()).isEqualTo(LinkResult.Status.THROTTLED);

        // other people are unaffected, and the block lifts after a minute
        assertThat(links.redeemFromDiscord("AAAAAA", DISCORD_A).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        clock.advanceSeconds(61);
        assertThat(links.redeemFromDiscord("AAAAAA", DISCORD_B).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
    }

    @Test
    void throttlingAppliesPerRedeemerNotPerCode() {
        for (int i = 0; i < 5; i++) {
            links.redeemFromMinecraft("ZZZZZ" + i, steve, "Steve");
        }

        assertThat(links.redeemFromMinecraft("ZZZZZZ", steve, "Steve").status()).isEqualTo(LinkResult.Status.THROTTLED);
        assertThat(links.redeemFromMinecraft("ZZZZZZ", alex, "Alex").status()).isEqualTo(LinkResult.Status.INVALID_CODE);
    }

    @Test
    void unlinkingByEitherSideNotifiesAndRemoves() {
        links.redeemFromDiscord(links.createMinecraftCode(steve, "Steve"), DISCORD_A);
        links.redeemFromDiscord(links.createMinecraftCode(alex, "Alex"), DISCORD_B);

        assertThat(links.unlinkMinecraft(steve)).isPresent();
        assertThat(links.unlinkDiscord(DISCORD_B)).isPresent();
        assertThat(links.unlinkMinecraft(steve)).isEmpty();
        assertThat(links.unlinkDiscord("999999999999999999")).isEmpty();

        assertThat(links.store().size()).isZero();
        assertThat(events).containsExactly("linked:Steve", "linked:Alex", "unlinked:Steve", "unlinked:Alex");
    }

    @Test
    void failedRedemptionsDoNotNotify() {
        links.redeemFromDiscord("NOPE12", DISCORD_A);

        assertThat(events).isEmpty();
    }

    @Test
    void expiryFollowsTheCurrentConfigurationValue() {
        final int[] minutes = {10};
        LinkStore store = new LinkStore(dir.resolve("other.json"), new RecordingLogger());
        LinkManager manager = new LinkManager(store, clock, () -> minutes[0]);

        String code = manager.createMinecraftCode(steve, "Steve");
        clock.advanceMinutes(3);
        minutes[0] = 1; // a new code made now would only live a minute
        String second = manager.createMinecraftCode(alex, "Alex");
        clock.advanceMinutes(2);

        assertThat(manager.redeemFromDiscord(second, DISCORD_B).status()).isEqualTo(LinkResult.Status.INVALID_CODE);
        assertThat(manager.redeemFromDiscord(code, DISCORD_A).isSuccess()).as("made under the 10 minute setting").isTrue();
    }
}
