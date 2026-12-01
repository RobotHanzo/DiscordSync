package io.github.robothanzo.discordsync.core.discord;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookNamesTest {

    @Test
    void ordinaryNamesPassThroughUnchanged() {
        assertThat(WebhookNames.sanitize("Steve_123")).isEqualTo("Steve_123");
    }

    @Test
    void forbiddenWordsAreBrokenUpInvisiblyInAnyCase() {
        for (String name : new String[] {"Discord", "xXDISCORDXx", "clyde", "MrClyde99", "everyone"}) {
            String sanitized = WebhookNames.sanitize(name);

            assertThat(sanitized.toLowerCase()).as(name).doesNotContain("discord").doesNotContain("clyde")
                .doesNotContain("everyone");
            assertThat(sanitized.replace("​", "")).as("visually the same").isEqualTo(name);
        }
    }

    @Test
    void atSignsCannotFormMentions() {
        assertThat(WebhookNames.sanitize("@here")).doesNotContain("@here");
        assertThat(WebhookNames.sanitize("@here").replace("​", "")).isEqualTo("@here");
    }

    @Test
    void lengthIsLimitedToEightyCharacters() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append('x');
        }

        assertThat(WebhookNames.sanitize(sb.toString())).hasSize(80);
    }

    @Test
    void emptyOrBlankNamesFallBackToSomethingValid() {
        assertThat(WebhookNames.sanitize("")).isEqualTo("Minecraft");
        assertThat(WebhookNames.sanitize("   ")).isEqualTo("Minecraft");
        assertThat(WebhookNames.sanitize(null)).isEqualTo("Minecraft");
        assertThat(WebhookNames.sanitize("​")).isEqualTo("Minecraft");
    }

    @Test
    void newlinesAreFlattened() {
        assertThat(WebhookNames.sanitize("a\nb\rc")).isEqualTo("a b c");
    }
}
