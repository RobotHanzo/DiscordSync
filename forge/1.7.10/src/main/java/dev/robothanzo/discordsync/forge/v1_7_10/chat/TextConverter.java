package dev.robothanzo.discordsync.forge.v1_7_10.chat;

import dev.robothanzo.discordsync.core.text.McText;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

/** Converts the core's version-neutral rich text into 1.7.10 chat components. */
public final class TextConverter {

    private TextConverter() {
    }

    public static IChatComponent toComponent(McText text) {
        ChatComponentText component = new ChatComponentText(text.text());
        ChatStyle style = component.getChatStyle();
        if (text.color() != null) {
            // The constant names are identical (BLACK ... WHITE), so a name lookup is exact.
            style.setColor(EnumChatFormatting.valueOf(text.color().name()));
        }
        if (text.isBold()) {
            style.setBold(Boolean.TRUE);
        }
        if (text.isItalic()) {
            style.setItalic(Boolean.TRUE);
        }
        if (text.isUnderlined()) {
            style.setUnderlined(Boolean.TRUE);
        }
        if (text.isStrikethrough()) {
            style.setStrikethrough(Boolean.TRUE);
        }
        if (text.isObfuscated()) {
            style.setObfuscated(Boolean.TRUE);
        }
        if (text.clickAction() != null) {
            style.setChatClickEvent(new ClickEvent(clickAction(text.clickAction()), text.clickValue()));
        }
        if (text.hover() != null) {
            style.setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, toComponent(text.hover())));
        }
        for (McText child : text.children()) {
            component.appendSibling(toComponent(child));
        }
        return component;
    }

    private static ClickEvent.Action clickAction(McText.ClickAction action) {
        switch (action) {
            case RUN_COMMAND:
                return ClickEvent.Action.RUN_COMMAND;
            case SUGGEST_COMMAND:
                return ClickEvent.Action.SUGGEST_COMMAND;
            case OPEN_URL:
            default:
                return ClickEvent.Action.OPEN_URL;
        }
    }
}
