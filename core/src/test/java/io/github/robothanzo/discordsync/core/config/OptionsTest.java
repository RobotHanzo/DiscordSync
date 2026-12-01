package io.github.robothanzo.discordsync.core.config;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards the option table itself: every entry must be usable by the file format and the in-game menu. */
class OptionsTest {

    @Test
    void pathsAreUniqueAndLowerKebabCase() {
        Set<String> seen = new HashSet<String>();
        for (ConfigOption<?> option : Options.all()) {
            assertThat(seen.add(option.path())).as("duplicate path " + option.path()).isTrue();
            assertThat(option.path()).matches("[a-z0-9]+(\\.[a-z0-9]+(-[a-z0-9]+)*)+");
        }
    }

    @Test
    void everyOptionHasADescriptionAndASection() {
        for (ConfigOption<?> option : Options.all()) {
            assertThat(option.description()).as(option.path()).isNotBlank();
            assertThat(Options.sections()).as(option.path()).contains(option.section());
        }
    }

    @Test
    void everySectionHasOptionsAndATitle() {
        for (String section : Options.sections()) {
            assertThat(Options.inSection(section)).as(section).isNotEmpty();
            assertThat(Options.sectionTitle(section)).isNotBlank();
            assertThat(Options.sectionDescription(section)).isNotBlank();
        }
    }

    @Test
    void everyEventTypeHasItsOwnEnabledAndMessageOptions() {
        for (EventType type : EventType.values()) {
            assertThat(Options.eventEnabled(type)).as(type.name()).isNotNull();
            assertThat(Options.eventMessage(type)).as(type.name()).isNotNull();
            assertThat(Options.eventMessage(type).path()).isEqualTo("events." + type.key() + ".message");
            assertThat(Options.eventMessage(type).defaultValue()).isEqualTo(type.defaultMessage());
        }
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void everyDefaultSurvivesBeingDisplayedAndParsedAgain() throws ConfigException {
        for (ConfigOption option : Options.all()) {
            String shown = option.codec().display(option.defaultValue());
            if (option.defaultValue() instanceof String && ((String) option.defaultValue()).contains("\n")) {
                continue; // multi-line text is shown escaped in the menu
            }
            Object parsed = option.codec().parse(shown);
            assertThat(parsed).as(option.path()).isEqualTo(option.defaultValue());
        }
    }

    @Test
    void secretsAndReconnectFlagsAreWhereTheyMatter() {
        assertThat(Options.TOKEN.isSecret()).isTrue();
        assertThat(Options.WEBHOOK_URL.isSecret()).as("a webhook url contains its token").isTrue();
        assertThat(Options.TOKEN.requiresReconnect()).isTrue();
        assertThat(Options.GUILD_ID.requiresReconnect()).isTrue();
        assertThat(Options.PRESENCE_TEXT.requiresReconnect()).isFalse();
    }

    @Test
    void secretsAreMaskedWhenDisplayed() {
        String shown = Options.TOKEN.display("abcdefghijklmnop");

        assertThat(shown).doesNotContain("abcdefgh").contains("16 chars");
        assertThat(Options.TOKEN.display("")).isEqualTo("(not set)");
    }

    @Test
    void topicIntervalRespectsDiscordsRateLimit() {
        assertThat(Options.TOPIC_INTERVAL.codec().typeName()).contains("300");
        List<String> problems = null;
        try {
            Options.TOPIC_INTERVAL.codec().parse("60");
        } catch (ConfigException e) {
            problems = e.problems();
        }
        assertThat(problems).as("below Discord's 2 edits / 10 minutes limit").isNotNull();
    }
}
