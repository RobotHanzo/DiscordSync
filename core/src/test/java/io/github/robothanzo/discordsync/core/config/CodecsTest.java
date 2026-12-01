package io.github.robothanzo.discordsync.core.config;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodecsTest {

    @Test
    void booleanAcceptsCommonSpellings() throws ConfigException {
        assertThat(Codecs.BOOLEAN.parse("TRUE")).isTrue();
        assertThat(Codecs.BOOLEAN.parse("yes")).isTrue();
        assertThat(Codecs.BOOLEAN.parse("off")).isFalse();
        assertThat(Codecs.BOOLEAN.fromYaml(Boolean.FALSE)).isFalse();
        assertThat(Codecs.BOOLEAN.fromYaml("true")).isTrue();
        assertThatThrownBy(() -> Codecs.BOOLEAN.parse("maybe")).isInstanceOf(ConfigException.class)
            .hasMessageContaining("true or false");
    }

    @Test
    void integerEnforcesItsRange() throws ConfigException {
        ConfigOption.Codec<Integer> codec = Codecs.integer(0, 4);

        assertThat(codec.parse(" 3 ")).isEqualTo(3);
        assertThat(codec.fromYaml(2L)).isEqualTo(2);
        assertThatThrownBy(() -> codec.parse("5")).hasMessageContaining("between 0 and 4");
        assertThatThrownBy(() -> codec.parse("-1")).hasMessageContaining("between 0 and 4");
        assertThatThrownBy(() -> codec.parse("three")).hasMessageContaining("whole number");
        assertThatThrownBy(() -> codec.parse("99999999999")).hasMessageContaining("between");
    }

    @Test
    void snowflakeAcceptsIdsAndTreatsZeroAsUnset() throws ConfigException {
        assertThat(Codecs.SNOWFLAKE_ID.parse(" 123456789012345678 ")).isEqualTo("123456789012345678");
        assertThat(Codecs.SNOWFLAKE_ID.parse("")).isEmpty();
        assertThat(Codecs.SNOWFLAKE_ID.parse("0")).isEmpty();
        // YAML parses a bare number as a Long: it must survive without losing digits
        assertThat(Codecs.SNOWFLAKE_ID.fromYaml(Long.valueOf(123456789012345678L))).isEqualTo("123456789012345678");
        assertThat(Codecs.SNOWFLAKE_ID.fromYaml(null)).isEmpty();
        assertThatThrownBy(() -> Codecs.SNOWFLAKE_ID.parse("not-an-id")).hasMessageContaining("Discord id");
        assertThatThrownBy(() -> Codecs.SNOWFLAKE_ID.parse("123")).hasMessageContaining("Discord id");
    }

    @Test
    void enumAcceptsAnyCaseAndSeparators() throws ConfigException {
        ConfigOption.Codec<WhitelistMode> codec = Codecs.enumeration(WhitelistMode.class);

        assertThat(codec.parse("linked")).isEqualTo(WhitelistMode.LINKED);
        assertThat(codec.parse(" Role ")).isEqualTo(WhitelistMode.ROLE);
        assertThat(Codecs.enumeration(PresenceStatus.class).parse("do-not-disturb"))
            .isEqualTo(PresenceStatus.DO_NOT_DISTURB);
        assertThat(codec.suggestions()).containsExactly("OFF", "LINKED", "ROLE");
        assertThatThrownBy(() -> codec.parse("nope")).hasMessageContaining("one of");
    }

    @Test
    void enumsAreWrittenQuotedSoYamlDoesNotTurnOffIntoABoolean() {
        ConfigOption.Codec<WhitelistMode> codec = Codecs.enumeration(WhitelistMode.class);

        assertThat(codec.toYaml(WhitelistMode.OFF)).isEqualTo("\"OFF\"");
    }

    @Test
    void anUnquotedOffTypedByHandStillMeansOff() throws ConfigException {
        // SnakeYAML hands us Boolean.FALSE for a bare `off` / `OFF` / `no`
        ConfigOption.Codec<WhitelistMode> codec = Codecs.enumeration(WhitelistMode.class);

        assertThat(codec.fromYaml(Boolean.FALSE)).isEqualTo(WhitelistMode.OFF);
        assertThatThrownBy(() -> codec.fromYaml(Boolean.TRUE)).isInstanceOf(ConfigException.class);
    }

    @Test
    void stringListsSplitTrimAndDeduplicate() throws ConfigException {
        assertThat(Codecs.STRING_LIST.parse(" a, b ,, a ,c")).containsExactly("a", "b", "c");
        assertThat(Codecs.STRING_LIST.fromYaml(Arrays.asList("x", " y ", "x"))).containsExactly("x", "y");
        assertThat(Codecs.STRING_LIST.fromYaml(null)).isEmpty();
        assertThat(Codecs.STRING_LIST.parse("")).isEmpty();
    }

    @Test
    void snowflakeListsRejectBadEntries() throws ConfigException {
        assertThat(Codecs.SNOWFLAKE_LIST.parse("123456789012345678, 876543210987654321"))
            .containsExactly("123456789012345678", "876543210987654321");
        assertThatThrownBy(() -> Codecs.SNOWFLAKE_LIST.parse("123456789012345678, oops"))
            .hasMessageContaining("oops");
        assertThat(Codecs.SNOWFLAKE_LIST.fromYaml(Arrays.asList(123456789012345678L)))
            .containsExactly("123456789012345678");
    }

    @Test
    void listsRenderAsYamlFlowSequences() {
        assertThat(Codecs.STRING_LIST.toYaml(Collections.<String>emptyList())).isEqualTo("[]");
        assertThat(Codecs.STRING_LIST.toYaml(Arrays.asList("a", "b\"c"))).isEqualTo("[\"a\", \"b\\\"c\"]");
    }

    @Test
    void quoteEscapesTheCharactersYamlCaresAbout() {
        assertThat(Codecs.quote("a\"b\\c\nd\te")).isEqualTo("\"a\\\"b\\\\c\\nd\\te\"");
        assertThat(Codecs.quote("\u0001")).isEqualTo("\"\\u0001\"");
        assertThat(Codecs.quote("")).isEqualTo("\"\"");
    }

    @Test
    void displayOfStringEscapesNewlinesForMenus() {
        List<String> none = Codecs.STRING.suggestions();
        assertThat(none).isEmpty();
        assertThat(Codecs.STRING.display("a\nb")).isEqualTo("a\\nb");
    }
}
