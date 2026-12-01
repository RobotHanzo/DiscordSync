package dev.robothanzo.discordsync.forge.v1_7_10.chat;

import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.text.McColor;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The real 1.7.10 chat component classes: the structure is what the client receives, so it is checked here. */
class ChatItemReplacerTest {

    private static final String PAYLOAD = "{id:276s,Count:1b,Damage:0s}";

    private static ItemSnapshot sword() {
        return ItemSnapshot.builder("minecraft:diamond_sword", "Diamond Sword").rarityColor(McColor.AQUA)
            .tooltipLine("§bDiamond Sword").tooltipLine("§7Sharpness V").hoverPayload(PAYLOAD).build();
    }

    /** A vanilla chat line: {@code <Steve> message}, the message being what Forge's link detection produced. */
    private static ChatComponentTranslation chat(String... messagePieces) {
        IChatComponent message = new ChatComponentText("");
        for (String piece : messagePieces) {
            message.appendText(piece);
        }
        return new ChatComponentTranslation("chat.type.text", new ChatComponentText("Steve"), message);
    }

    private static IChatComponent messageOf(ChatComponentTranslation line) {
        return (IChatComponent) line.getFormatArgs()[1];
    }

    @SuppressWarnings("unchecked")
    private static List<IChatComponent> flatten(IChatComponent component) {
        List<IChatComponent> out = new ArrayList<IChatComponent>();
        Iterator<IChatComponent> it = component.iterator();
        while (it.hasNext()) {
            out.add(it.next());
        }
        return out;
    }

    private static IChatComponent itemPart(ChatComponentTranslation line) {
        for (IChatComponent part : flatten(messageOf(line))) {
            if (part.getChatStyle().getChatHoverEvent() != null) {
                return part;
            }
        }
        return null;
    }

    @Test
    void theTokenBecomesTheItemInTheMiddleOfTheText() {
        ChatComponentTranslation result = ChatItemReplacer.replace(chat("look at ", "my [item] now"), "[item]", sword());

        assertThat(messageOf(result).getUnformattedText()).isEqualTo("look at my [Diamond Sword] now");
    }

    @Test
    void theItemIsColoredByRarityAndShowsTheGamesOwnTooltipOnHover() {
        ChatComponentTranslation result = ChatItemReplacer.replace(chat("[item]"), "[item]", sword());

        IChatComponent item = itemPart(result);
        assertThat(item).isNotNull();
        assertThat(item.getUnformattedTextForChat()).isEqualTo("[Diamond Sword]");
        assertThat(item.getChatStyle().getColor()).isEqualTo(EnumChatFormatting.AQUA);
        HoverEvent hover = item.getChatStyle().getChatHoverEvent();
        assertThat(hover.getAction()).isEqualTo(HoverEvent.Action.SHOW_ITEM);
        assertThat(hover.getValue().getUnformattedText()).isEqualTo(PAYLOAD);
    }

    @Test
    void aStackShowsItsCount() {
        ItemSnapshot stack = ItemSnapshot.builder("minecraft:cobblestone", "Cobblestone").count(64)
            .hoverPayload(PAYLOAD).build();

        ChatComponentTranslation result = ChatItemReplacer.replace(chat("[item]"), "[item]", stack);

        assertThat(messageOf(result).getUnformattedText()).isEqualTo("[Cobblestone x64]");
    }

    @Test
    void everyOccurrenceIsReplacedAndTheCaseDoesNotMatter() {
        ChatComponentTranslation result = ChatItemReplacer.replace(chat("[item] or [ITEM] or [Item]"), "[item]", sword());

        assertThat(messageOf(result).getUnformattedText())
            .isEqualTo("[Diamond Sword] or [Diamond Sword] or [Diamond Sword]");
        int items = 0;
        for (IChatComponent part : flatten(messageOf(result))) {
            if (part.getChatStyle().getChatHoverEvent() != null) {
                items++;
            }
        }
        assertThat(items).isEqualTo(3);
    }

    @Test
    void aLineWithoutTheTokenIsReturnedUntouched() {
        ChatComponentTranslation line = chat("nothing to see");

        assertThat(ChatItemReplacer.replace(line, "[item]", sword())).isSameAs(line);
    }

    @Test
    void theSenderAndTheTranslationKeyAreKept() {
        ChatComponentTranslation line = chat("[item]");
        Object sender = line.getFormatArgs()[0];

        ChatComponentTranslation result = ChatItemReplacer.replace(line, "[item]", sword());

        assertThat(result.getKey()).isEqualTo("chat.type.text");
        assertThat(result.getFormatArgs()[0]).isSameAs(sender);
    }

    @Test
    void linksAroundTheTokenKeepTheirClickEvents() {
        IChatComponent message = new ChatComponentText("");
        message.appendText("see [item] at ");
        IChatComponent link = new ChatComponentText("example.com");
        link.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "http://example.com"));
        message.appendSibling(link);
        ChatComponentTranslation line = new ChatComponentTranslation("chat.type.text", new ChatComponentText("Steve"),
            message);

        ChatComponentTranslation result = ChatItemReplacer.replace(line, "[item]", sword());

        assertThat(messageOf(result).getUnformattedText()).isEqualTo("see [Diamond Sword] at example.com");
        boolean linkKept = false;
        for (IChatComponent part : flatten(messageOf(result))) {
            ClickEvent click = part.getChatStyle().getChatClickEvent();
            linkKept |= click != null && click.getValue().equals("http://example.com");
        }
        assertThat(linkKept).isTrue();
    }

    @Test
    void textAroundTheTokenKeepsItsFormatting() {
        ChatComponentText styled = new ChatComponentText("bold [item] text");
        styled.getChatStyle().setBold(Boolean.TRUE).setColor(EnumChatFormatting.RED);
        IChatComponent message = new ChatComponentText("");
        message.appendSibling(styled);
        ChatComponentTranslation line = new ChatComponentTranslation("chat.type.text", new ChatComponentText("Steve"),
            message);

        ChatComponentTranslation result = ChatItemReplacer.replace(line, "[item]", sword());

        IChatComponent before = flatten(messageOf(result)).get(2);
        assertThat(before.getUnformattedTextForChat()).isEqualTo("bold ");
        assertThat(before.getChatStyle().getBold()).isTrue();
        assertThat(before.getChatStyle().getColor()).isEqualTo(EnumChatFormatting.RED);
    }

    @Test
    void anotherModsDifferentChatFormatStillWorks() {
        ChatComponentTranslation line = new ChatComponentTranslation("mod.chat.format", new ChatComponentText("[Admin]"),
            new ChatComponentText("Steve"), new ChatComponentText("hi [item]"));

        ChatComponentTranslation result = ChatItemReplacer.replace(line, "[item]", sword());

        assertThat(result.getKey()).isEqualTo("mod.chat.format");
        assertThat(((IChatComponent) result.getFormatArgs()[2]).getUnformattedText()).isEqualTo("hi [Diamond Sword]");
        assertThat(((IChatComponent) result.getFormatArgs()[0]).getUnformattedText()).isEqualTo("[Admin]");
    }

    @Test
    void aTokenNestedInAnotherTranslationIsFound() {
        ChatComponentTranslation inner = new ChatComponentTranslation("some.wrapper", new ChatComponentText("[item]"));
        ChatComponentTranslation line = new ChatComponentTranslation("chat.type.text", new ChatComponentText("Steve"), inner);

        ChatComponentTranslation result = ChatItemReplacer.replace(line, "[item]", sword());

        IChatComponent rebuilt = (IChatComponent) result.getFormatArgs()[1];
        assertThat(rebuilt).isInstanceOf(ChatComponentTranslation.class);
        assertThat(((IChatComponent) ((ChatComponentTranslation) rebuilt).getFormatArgs()[0]).getUnformattedText())
            .isEqualTo("[Diamond Sword]");
    }

    // ------------------------------------------------------------------ hover safety

    private static String repeat(char c, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static ItemSnapshot bookWithPayloadOf(int characters, char filler) {
        return ItemSnapshot.builder("minecraft:written_book", "Big Book").rarityColor(McColor.GOLD)
            .tooltipLine("§6Big Book").tooltipLine("§7by Steve")
            .hoverPayload("{id:387s,tag:{pages:[" + repeat(filler, characters)).build();
    }

    private static List<HoverEvent.Action> hoverActions(ChatComponentTranslation line) {
        List<HoverEvent.Action> actions = new ArrayList<HoverEvent.Action>();
        for (IChatComponent part : flatten(messageOf(line))) {
            HoverEvent hover = part.getChatStyle().getChatHoverEvent();
            if (hover != null) {
                actions.add(hover.getAction());
            }
        }
        return actions;
    }

    @Test
    void anItemTooBigToSendShowsTheRebuiltTooltipTextInstead() {
        IChatComponent item = ChatItemReplacer.itemComponent(bookWithPayloadOf(ChatItemReplacer.HOVER_BUDGET, 'x'));

        HoverEvent hover = item.getChatStyle().getChatHoverEvent();
        assertThat(hover.getAction()).isEqualTo(HoverEvent.Action.SHOW_TEXT);
        assertThat(hover.getValue().getUnformattedText()).isEqualTo("§6Big Book\n§7by Steve");
    }

    @Test
    void characterGsonExpandsCountTowardsTheBudget() {
        // 3000 apostrophes are only 3000 characters long, but become 18000 once the game writes them as '.
        assertThat(ChatItemReplacer.jsonLength(repeat('\'', 3000))).isEqualTo(18_000);
        assertThat(ChatItemReplacer.jsonLength("a\"b\\c")).isEqualTo(1 + 2 + 1 + 2 + 1);
        assertThat(ChatItemReplacer.jsonLength("§")).isEqualTo(6);
        IChatComponent item = ChatItemReplacer.itemComponent(bookWithPayloadOf(3000, '\''));

        assertThat(item.getChatStyle().getChatHoverEvent().getAction()).isEqualTo(HoverEvent.Action.SHOW_TEXT);
    }

    @Test
    void typingTheTokenManyTimesCannotPushTheLineOverThePacketLimit() {
        // Each item alone would fit, but a dozen of them would be a chat packet the client refuses to read.
        ItemSnapshot book = bookWithPayloadOf(5_000, 'x');

        ChatComponentTranslation result = ChatItemReplacer.replace(
            chat("[item] [item] [item] [item] [item] [item] [item] [item] [item] [item] [item] [item]"), "[item]", book);

        List<HoverEvent.Action> actions = hoverActions(result);
        assertThat(actions).as("the first ones get the full item, later ones a short text or nothing")
            .startsWith(HoverEvent.Action.SHOW_ITEM, HoverEvent.Action.SHOW_ITEM, HoverEvent.Action.SHOW_ITEM);
        assertThat(actions.size()).isLessThan(12);
        assertThat(actions).contains(HoverEvent.Action.SHOW_TEXT);
        assertThat(messageOf(result).getUnformattedText().split("\\[Big Book\\]", -1)).as("all twelve are still shown")
            .hasSize(13);
        long total = 0;
        for (IChatComponent part : flatten(messageOf(result))) {
            HoverEvent hover = part.getChatStyle().getChatHoverEvent();
            if (hover != null) {
                total += ChatItemReplacer.jsonLength(hover.getValue().getUnformattedText());
            }
        }
        assertThat(total).as("serialized hover data of the whole line").isLessThan(ChatItemReplacer.HOVER_BUDGET);
    }

    @Test
    void whenNothingFitsAnymoreTheItemIsStillShownJustWithoutATooltip() {
        ItemSnapshot lore = ItemSnapshot.builder("mod:x", "X").tooltipLine("§fX").tooltipLine(repeat('<', 1_500))
            .hoverPayload(repeat('x', 14_000)).build();

        ChatComponentTranslation result = ChatItemReplacer.replace(
            chat("[item] [item] [item] [item] [item] [item] [item]"), "[item]", lore);

        assertThat(messageOf(result).getUnformattedText()).isEqualTo(
            "[X] [X] [X] [X] [X] [X] [X]");
        assertThat(hoverActions(result).size()).isLessThan(7);
    }

    @Test
    void theFallbackTextIsCutSoALongLoreCannotInflateTheLine() {
        ItemSnapshot lore = ItemSnapshot.builder("mod:x", "X").tooltipLine("§fX").tooltipLine(repeat('y', 50_000)).build();

        HoverEvent hover = ChatItemReplacer.itemComponent(lore).getChatStyle().getChatHoverEvent();

        assertThat(hover.getValue().getUnformattedText().length()).isLessThanOrEqualTo(ChatItemReplacer.MAX_TEXT_TOOLTIP);
    }

    @Test
    void anItemWithNoDataStillGetsATextTooltip() {
        ItemSnapshot item = ItemSnapshot.builder("mod:x", "X").tooltipLine("§fX").build();

        HoverEvent hover = ChatItemReplacer.itemComponent(item).getChatStyle().getChatHoverEvent();

        assertThat(hover.getAction()).isEqualTo(HoverEvent.Action.SHOW_TEXT);
    }

    @Test
    void theNameCannotCarryFormattingIntoTheChat() {
        ItemSnapshot item = ItemSnapshot.builder("mod:x", "§kEvil§r").hoverPayload(PAYLOAD).build();

        assertThat(ChatItemReplacer.itemComponent(item).getUnformattedTextForChat()).isEqualTo("[Evil]");
    }
}
