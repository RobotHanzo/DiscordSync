package dev.robothanzo.discordsync.forge.v1_7_10.chat;

import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs against the real 1.7.10 chat classes, so a wrong constant or event mapping fails here, not on a server. */
class TextConverterTest {

    @Test
    void everyCoreColorMapsToTheMinecraftColorWithTheSameCode() {
        for (McColor color : McColor.values()) {
            EnumChatFormatting formatting = EnumChatFormatting.valueOf(color.name());

            assertThat(formatting.toString()).as(color.name()).isEqualTo("§" + color.code());
        }
    }

    @Test
    void convertsTextAndStyle() {
        IChatComponent component = TextConverter.toComponent(
            McText.of("hello").color(McColor.GREEN).bold().italic().underlined().strikethrough().obfuscated());

        assertThat(component).isInstanceOf(ChatComponentText.class);
        assertThat(component.getUnformattedText()).isEqualTo("hello");
        assertThat(component.getChatStyle().getColor()).isEqualTo(EnumChatFormatting.GREEN);
        assertThat(component.getChatStyle().getBold()).isTrue();
        assertThat(component.getChatStyle().getItalic()).isTrue();
        assertThat(component.getChatStyle().getUnderlined()).isTrue();
        assertThat(component.getChatStyle().getStrikethrough()).isTrue();
        assertThat(component.getChatStyle().getObfuscated()).isTrue();
    }

    @Test
    void unstyledTextStaysUnstyled() {
        IChatComponent component = TextConverter.toComponent(McText.of("plain"));

        assertThat(component.getChatStyle().getColor()).isNull();
        assertThat(component.getChatStyle().getBold()).isFalse();
        assertThat(component.getChatStyle().getChatClickEvent()).isNull();
    }

    @Test
    void childrenBecomeSiblingsInOrder() {
        McText text = McText.empty().append(McText.of("a").color(McColor.RED)).append("b").append(McText.of("c").bold());

        IChatComponent component = TextConverter.toComponent(text);

        @SuppressWarnings("unchecked")
        List<IChatComponent> siblings = component.getSiblings();
        assertThat(siblings).hasSize(3);
        assertThat(component.getUnformattedText()).isEqualTo("abc");
        assertThat(siblings.get(0).getChatStyle().getColor()).isEqualTo(EnumChatFormatting.RED);
        assertThat(siblings.get(2).getChatStyle().getBold()).isTrue();
    }

    @Test
    void clickEventsMapToTheRightActions() {
        ClickEvent run = TextConverter.toComponent(McText.of("x").onClickRun("/discord help")).getChatStyle().getChatClickEvent();
        ClickEvent suggest = TextConverter.toComponent(McText.of("x").onClickSuggest("/discord config set ")).getChatStyle().getChatClickEvent();
        ClickEvent url = TextConverter.toComponent(McText.of("x").onClickOpenUrl("https://github.com/RobotHanzo/DiscordSync/issues"))
            .getChatStyle().getChatClickEvent();

        assertThat(run.getAction()).isEqualTo(ClickEvent.Action.RUN_COMMAND);
        assertThat(run.getValue()).isEqualTo("/discord help");
        assertThat(suggest.getAction()).isEqualTo(ClickEvent.Action.SUGGEST_COMMAND);
        assertThat(suggest.getValue()).isEqualTo("/discord config set ");
        assertThat(url.getAction()).isEqualTo(ClickEvent.Action.OPEN_URL);
        assertThat(url.getValue()).isEqualTo("https://github.com/RobotHanzo/DiscordSync/issues");
    }

    @Test
    void everyClickActionIsAllowedInChat() {
        // the client silently ignores click events whose action is not permitted in chat
        for (McText.ClickAction action : McText.ClickAction.values()) {
            McText text = McText.of("x");
            switch (action) {
                case RUN_COMMAND:
                    text.onClickRun("/x");
                    break;
                case SUGGEST_COMMAND:
                    text.onClickSuggest("/x");
                    break;
                default:
                    text.onClickOpenUrl("https://example.com");
            }

            ClickEvent event = TextConverter.toComponent(text).getChatStyle().getChatClickEvent();

            assertThat(event.getAction().shouldAllowInChat()).as(action.name()).isTrue();
        }
    }

    @Test
    void hoverTextBecomesAShowTextEvent() {
        IChatComponent component = TextConverter.toComponent(McText.of("x").onHover("&7Open the §ctracker"));

        HoverEvent hover = component.getChatStyle().getChatHoverEvent();
        assertThat(hover.getAction()).isEqualTo(HoverEvent.Action.SHOW_TEXT);
        assertThat(hover.getValue().getUnformattedText()).isEqualTo("Open the tracker");
        assertThat(hover.getAction().shouldAllowInChat()).isTrue();
    }

    @Test
    void aLegacyTemplateRendersWithItsColorsOnTheFormattedText() {
        IChatComponent component = TextConverter.toComponent(McText.fromLegacy("&9[Discord] &fAlex"));

        assertThat(component.getUnformattedText()).isEqualTo("[Discord] Alex");
        assertThat(component.getFormattedText()).contains("§9[Discord] ").contains("§fAlex");
    }
}
