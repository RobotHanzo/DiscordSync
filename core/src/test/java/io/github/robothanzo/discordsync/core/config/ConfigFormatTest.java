package io.github.robothanzo.discordsync.core.config;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigFormatTest {

    @Test
    void renderedDefaultsParseBackToTheSameValues() throws ConfigException {
        String yaml = ConfigFormat.render(DiscordSyncConfig.defaults(), "test");

        ConfigFormat.ParseResult parsed = ConfigFormat.parse(yaml);

        assertThat(parsed.isComplete()).as("every option is present in the generated file").isTrue();
        assertThat(parsed.warnings()).isEmpty();
        assertThat(parsed.config().changedFrom(DiscordSyncConfig.defaults())).isEmpty();
    }

    @Test
    void everyNonDefaultValueRoundTripsThroughTheFile() throws ConfigException {
        DiscordSyncConfig custom = DiscordSyncConfig.defaults()
            .with(Options.TOKEN, "tok\"en\\with\nodd chars")
            .with(Options.CHAT_CHANNEL, "123456789012345678")
            .with(Options.ADMIN_ROLES, Arrays.asList("111111111111111111", "222222222222222222"))
            .with(Options.WHITELIST_MODE, WhitelistMode.ROLE)
            .with(Options.PRESENCE_INTERVAL, 99)
            .with(Options.ESCAPE_MARKDOWN, true)
            .with(Options.DISCORD_FORMAT, "&c[D] {author} » {message}")
            .with(Options.eventMessage(EventType.DEATH), "R.I.P. {message} 💀")
            .with(Options.BYPASS_PLAYERS, Arrays.asList("Notch", "069a79f4-44e9-4726-a5be-fca90e38aaf5"));

        DiscordSyncConfig back = ConfigFormat.parse(ConfigFormat.render(custom, "test")).config();

        assertThat(back.changedFrom(custom)).isEmpty();
        assertThat(back.get(Options.TOKEN)).isEqualTo("tok\"en\\with\nodd chars");
        assertThat(back.get(Options.eventMessage(EventType.DEATH))).isEqualTo("R.I.P. {message} 💀");
    }

    @Test
    void generatedFileExplainsEverySetting() {
        String yaml = ConfigFormat.render(DiscordSyncConfig.defaults(), "1.2.3");

        assertThat(yaml).startsWith("# DiscordSync 1.2.3");
        for (ConfigOption<?> option : Options.all()) {
            assertThat(yaml).as("a comment for " + option.path())
                .contains("# " + option.description().split("\n")[0]);
        }
        assertThat(yaml).contains("# BOT STATUS").contains("# ACCOUNT LINKING");
    }

    @Test
    void missingOptionsTakeDefaultsAndMarkTheFileIncomplete() throws ConfigException {
        ConfigFormat.ParseResult parsed = ConfigFormat.parse("presence:\n  text: \"hello\"\n");

        assertThat(parsed.isComplete()).isFalse();
        assertThat(parsed.config().get(Options.PRESENCE_TEXT)).isEqualTo("hello");
        assertThat(parsed.config().get(Options.PRESENCE_INTERVAL)).isEqualTo(30);
    }

    @Test
    void emptyFileMeansAllDefaults() throws ConfigException {
        assertThat(ConfigFormat.parse("").config().changedFrom(DiscordSyncConfig.defaults())).isEmpty();
        assertThat(ConfigFormat.parse("# only a comment\n").isComplete()).isFalse();
    }

    @Test
    void unknownKeysAreWarnedAboutNotFatal() throws ConfigException {
        ConfigFormat.ParseResult parsed = ConfigFormat.parse("chat:\n  colour-codes: true\nbogus: 1\n");

        assertThat(parsed.warnings()).anyMatch(w -> w.contains("chat.colour-codes"))
            .anyMatch(w -> w.contains("bogus"));
    }

    @Test
    void allInvalidValuesAreReportedTogether() {
        String yaml = "general:\n  admin-op-level: 9\ndiscord:\n  chat-channel-id: \"nope\"\n"
            + "presence:\n  interval-seconds: 1\n  status: SIDEWAYS\n";

        assertThatThrownBy(() -> ConfigFormat.parse(yaml)).isInstanceOfSatisfying(ConfigException.class, e ->
            assertThat(e.problems()).hasSize(4)
                .anyMatch(p -> p.startsWith("general.admin-op-level"))
                .anyMatch(p -> p.startsWith("discord.chat-channel-id"))
                .anyMatch(p -> p.startsWith("presence.interval-seconds"))
                .anyMatch(p -> p.startsWith("presence.status")));
    }

    @Test
    void malformedYamlGivesAFriendlyError() {
        assertThatThrownBy(() -> ConfigFormat.parse("discord: [unclosed")).isInstanceOf(ConfigException.class)
            .hasMessageContaining("not valid YAML");
        assertThatThrownBy(() -> ConfigFormat.parse("- just\n- a list\n")).isInstanceOf(ConfigException.class)
            .hasMessageContaining("mapping");
    }

    @Test
    void handWrittenUnquotedOffIsUnderstood() throws ConfigException {
        // regression: found by booting a real server, where /discord reload rejected the file we had just written
        assertThat(ConfigFormat.parse("linking:\n  whitelist-mode: off\n").config().get(Options.WHITELIST_MODE))
            .isEqualTo(WhitelistMode.OFF);
        assertThat(ConfigFormat.parse("linking:\n  whitelist-mode: LINKED\n").config().get(Options.WHITELIST_MODE))
            .isEqualTo(WhitelistMode.LINKED);
    }

    @Test
    void numericSnowflakesWrittenWithoutQuotesAreAccepted() throws ConfigException {
        ConfigFormat.ParseResult parsed = ConfigFormat.parse(
            "discord:\n  chat-channel-id: 123456789012345678\n  admin-role-ids: [111111111111111111]\n");

        assertThat(parsed.config().get(Options.CHAT_CHANNEL)).isEqualTo("123456789012345678");
        assertThat(parsed.config().get(Options.ADMIN_ROLES)).containsExactly("111111111111111111");
    }

    @Test
    void yamlIsParsedSafelyWithoutInstantiatingArbitraryClasses() {
        String yaml = "presence:\n  text: !!java.lang.ProcessBuilder [[calc]]\n";

        assertThatThrownBy(() -> ConfigFormat.parse(yaml)).isInstanceOf(ConfigException.class);
    }
}
