package io.github.robothanzo.discordsync.core.text;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TemplatesTest {

    private static Map<String, String> values(String... kv) {
        Map<String, String> map = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }

    @Test
    void applyReplacesKnownPlaceholders() {
        assertThat(Templates.apply("**{player}** » {message}", values("player", "Steve", "message", "hi")))
            .isEqualTo("**Steve** » hi");
    }

    @Test
    void applyLeavesUnknownPlaceholdersAndStrayBracesAlone() {
        assertThat(Templates.apply("{nope} {player", values("player", "Steve")))
            .isEqualTo("{nope} {player");
        assertThat(Templates.apply("a } b { c", Collections.<String, String>emptyMap())).isEqualTo("a } b { c");
    }

    @Test
    void applyDoesNotRescanInsertedValues() {
        // a value that itself looks like a placeholder must not be expanded again
        assertThat(Templates.apply("{a}", values("a", "{b}", "b", "BOOM"))).isEqualTo("{b}");
    }

    @Test
    void renderStylesLiteralPartsAndKeepsSurroundingStyleForValues() {
        McText text = Templates.render("&9[D] &f{author}&7: &f{message}", values("author", "Alex", "message", "hello"));

        assertThat(text.toPlain()).isEqualTo("[D] Alex: hello");
        McText author = find(text, "Alex");
        assertThat(author.color()).isEqualTo(McColor.WHITE);
        McText message = find(text, "hello");
        assertThat(message.color()).isEqualTo(McColor.WHITE);
        assertThat(find(text, "[D] ").color()).isEqualTo(McColor.BLUE);
    }

    @Test
    void renderNeverParsesColorCodesInsideValues() {
        // A Discord user typing "&c&lSERVER" must not be able to recolor the server's chat.
        McText text = Templates.render("&f{author}: &7{message}",
            values("author", "Eve", "message", "&c&lI AM THE SERVER §4"));

        assertThat(text.toPlain()).isEqualTo("Eve: &c&lI AM THE SERVER §4");
        McText message = find(text, "&c&lI AM THE SERVER §4");
        assertThat(message.color()).isEqualTo(McColor.GRAY);
        assertThat(message.isBold()).isFalse();
    }

    @Test
    void renderHandlesValueAtStartAndEndAndAdjacent() {
        McText text = Templates.render("{a}{b}", values("a", "x", "b", "y"));

        assertThat(text.toPlain()).isEqualTo("xy");
    }

    @Test
    void renderLeavesUnknownPlaceholdersVisible() {
        assertThat(Templates.render("&a{unknown}", Collections.<String, String>emptyMap()).toPlain())
            .isEqualTo("{unknown}");
    }

    private static McText find(McText root, String text) {
        for (McText child : root.children()) {
            if (child.text().equals(text)) {
                return child;
            }
        }
        throw new AssertionError("no segment with text '" + text + "' in " + root.toPlain());
    }
}
