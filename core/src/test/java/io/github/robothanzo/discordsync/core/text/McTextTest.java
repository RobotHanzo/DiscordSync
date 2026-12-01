package io.github.robothanzo.discordsync.core.text;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class McTextTest {

    @Test
    void parsesColorCodesIntoStyledSegments() {
        McText text = McText.fromLegacy("&9[Discord] &fhello");

        List<McText> parts = text.children();
        assertThat(parts).hasSize(2);
        assertThat(parts.get(0).text()).isEqualTo("[Discord] ");
        assertThat(parts.get(0).color()).isEqualTo(McColor.BLUE);
        assertThat(parts.get(1).text()).isEqualTo("hello");
        assertThat(parts.get(1).color()).isEqualTo(McColor.WHITE);
    }

    @Test
    void colorCodeResetsPreviousStyles() {
        McText text = McText.fromLegacy("&lbold&cred");

        assertThat(text.children().get(0).isBold()).isTrue();
        assertThat(text.children().get(1).color()).isEqualTo(McColor.RED);
        assertThat(text.children().get(1).isBold()).as("a color code clears bold, like the vanilla client").isFalse();
    }

    @Test
    void resetCodeClearsEverything() {
        McText text = McText.fromLegacy("&c&lstrong&rplain");

        McText plain = text.children().get(1);
        assertThat(plain.color()).isNull();
        assertThat(plain.isBold()).isFalse();
    }

    @Test
    void acceptsSectionSignCodesToo() {
        McText text = McText.fromLegacy("§ahi");

        assertThat(text.children().get(0).color()).isEqualTo(McColor.GREEN);
    }

    @Test
    void ampersandNotFollowedByCodeIsLiteral() {
        McText text = McText.fromLegacy("fish & chips &z");

        assertThat(text.toPlain()).isEqualTo("fish & chips &z");
    }

    @Test
    void toPlainDropsFormatting() {
        assertThat(McText.fromLegacy("&c&lHello &rworld").toPlain()).isEqualTo("Hello world");
    }

    @Test
    void toLegacyEmitsCodesThatRoundTrip() {
        McText original = McText.fromLegacy("&cred &lbold");

        String legacy = original.toLegacy();
        McText again = McText.fromLegacy(legacy);

        assertThat(again.toPlain()).isEqualTo("red bold");
        assertThat(again.children()).anyMatch(part -> part.isBold() && part.color() == McColor.RED);
    }

    @Test
    void childrenInheritTheParentsStyleWhenConvertedToLegacy() {
        McText parent = McText.of("a").color(McColor.GREEN).bold().append(McText.of("b"));

        String legacy = parent.toLegacy();

        assertThat(legacy).contains("§a").contains("§l");
        assertThat(legacy.indexOf('b')).isGreaterThan(legacy.indexOf('a'));
        // the child "b" must itself be preceded by the inherited green+bold
        assertThat(legacy.substring(legacy.indexOf('a') + 1)).contains("§a§lb");
    }

    @Test
    void withTextKeepsStyleButDropsEvents() {
        McText styled = McText.of("x").color(McColor.RED).italic().onClickRun("/cmd");

        McText copy = styled.withText("y");

        assertThat(copy.text()).isEqualTo("y");
        assertThat(copy.color()).isEqualTo(McColor.RED);
        assertThat(copy.isItalic()).isTrue();
        assertThat(copy.clickAction()).isNull();
    }

    @Test
    void clickAndHoverAreRecorded() {
        McText text = McText.of("link").onClickOpenUrl("https://example.com").onHover("&7tip");

        assertThat(text.clickAction()).isEqualTo(McText.ClickAction.OPEN_URL);
        assertThat(text.clickValue()).isEqualTo("https://example.com");
        assertThat(text.hover().toPlain()).isEqualTo("tip");
    }

    @Test
    void emptyAndNullInputsAreSafe() {
        assertThat(McText.fromLegacy(null).toPlain()).isEmpty();
        assertThat(McText.fromLegacy("").toPlain()).isEmpty();
        assertThat(McText.of(null).toPlain()).isEmpty();
    }
}
