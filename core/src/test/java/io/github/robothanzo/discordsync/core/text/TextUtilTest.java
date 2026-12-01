package io.github.robothanzo.discordsync.core.text;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilTest {

    @Test
    void stripFormattingRemovesCodesAndStraySectionSigns() {
        assertThat(TextUtil.stripFormatting("§cRed §lbold§r plain §")).isEqualTo("Red bold plain ");
    }

    @Test
    void escapeMarkdownEscapesEverythingDiscordWouldFormat() {
        assertThat(TextUtil.escapeMarkdown("*b* _i_ ~s~ `c` |s| > # [l] \\"))
            .isEqualTo("\\*b\\* \\_i\\_ \\~s\\~ \\`c\\` \\|s\\| \\> \\# \\[l\\] \\\\");
    }

    @Test
    void toChatLineIsOneSafeLine() {
        String line = TextUtil.toChatLine("hello\n§cworld\t!\u0007  again", 100);

        assertThat(line).isEqualTo("hello world! again");
    }

    @Test
    void toChatLineTruncatesWithEllipsis() {
        String line = TextUtil.toChatLine("abcdefghij", 5);

        assertThat(line).isEqualTo("abcd…");
        assertThat(line.length()).isEqualTo(5);
    }

    @Test
    void formatDurationPicksTheRightUnits() {
        assertThat(TextUtil.formatDuration(45)).isEqualTo("45s");
        assertThat(TextUtil.formatDuration(5 * 60 + 3)).isEqualTo("5m 3s");
        assertThat(TextUtil.formatDuration(3600 + 120)).isEqualTo("1h 2m");
        assertThat(TextUtil.formatDuration(2 * 86400 + 3 * 3600 + 4 * 60)).isEqualTo("2d 3h 4m");
        assertThat(TextUtil.formatDuration(-5)).isEqualTo("0s");
    }

    @Test
    void oneDecimalIsLocaleIndependentAndHandlesUnknown() {
        java.util.Locale previous = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY); // would print "19,8" with the default locale
            assertThat(TextUtil.oneDecimal(19.84)).isEqualTo("19.8");
        } finally {
            java.util.Locale.setDefault(previous);
        }
        assertThat(TextUtil.oneDecimal(Double.NaN)).isEqualTo("?");
        assertThat(TextUtil.oneDecimal(Double.POSITIVE_INFINITY)).isEqualTo("?");
    }
}
