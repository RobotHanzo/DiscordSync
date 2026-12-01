package dev.robothanzo.discordsync.forge.v1_7_10.chat;

import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.ItemToken;
import dev.robothanzo.discordsync.core.text.TextUtil;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Puts the player's item into a chat line in place of the item token.
 *
 * <p>The line arrives as a {@code chat.type.text} translation whose second argument is the text the player typed
 * (split into pieces by Forge's link detection). Other mods may have changed that structure, so this walks the
 * whole component tree and replaces the token in whichever text node holds it, rebuilding only the nodes it must.
 *
 * <p><b>Packet size.</b> Hovering an item sends the item's full data inside the chat packet, and a 1.7.10 client
 * drops the connection when a chat packet is longer than 32767 characters. One written book is already thousands of
 * characters, and a player may type the token many times, so every message has a {@link Budget} for hover data: an
 * item that no longer fits falls back to a short plain-text tooltip, and finally to no tooltip at all.
 */
public final class ChatItemReplacer {

    /**
     * Estimated serialized characters of hover data one chat line may carry. Far below the packet limit, which also
     * has to hold the sender, the text and the JSON around them.
     */
    static final int HOVER_BUDGET = 16_000;
    /** The fallback tooltip text is cut to this many characters, so even it cannot be abused. */
    static final int MAX_TEXT_TOOLTIP = 1_500;
    /** JSON structure around one hover value. */
    private static final int OVERHEAD = 150;

    /** What is left of a line's hover data allowance. */
    private static final class Budget {
        int remaining = HOVER_BUDGET;
    }

    private ChatItemReplacer() {
    }

    /**
     * @return the component with every token replaced; the same instance when it holds no token
     */
    public static ChatComponentTranslation replace(ChatComponentTranslation component, String token, ItemSnapshot item) {
        IChatComponent result = transform(component, token, item, new Budget());
        return result instanceof ChatComponentTranslation ? (ChatComponentTranslation) result : component;
    }

    private static IChatComponent transform(IChatComponent component, String token, ItemSnapshot item, Budget budget) {
        if (component instanceof ChatComponentText) {
            return transformText((ChatComponentText) component, token, item, budget);
        }
        if (component instanceof ChatComponentTranslation) {
            return transformTranslation((ChatComponentTranslation) component, token, item, budget);
        }
        transformSiblings(component, token, item, budget);
        return component;
    }

    /** A text node that holds the token becomes the text before it, the item, and the text after it. */
    private static IChatComponent transformText(ChatComponentText node, String token, ItemSnapshot item, Budget budget) {
        String text = node.getChatComponentText_TextValue();
        if (!ItemToken.contains(text, token)) {
            transformSiblings(node, token, item, budget);
            return node;
        }
        List<String> pieces = ItemToken.split(text, token);
        ChatComponentText container = new ChatComponentText("");
        container.setChatStyle(node.getChatStyle().createShallowCopy());
        for (int i = 0; i < pieces.size(); i++) {
            if (!pieces.get(i).isEmpty()) {
                container.appendSibling(new ChatComponentText(pieces.get(i)));
            }
            if (i < pieces.size() - 1) {
                container.appendSibling(itemComponent(item, budget));
            }
        }
        for (Object sibling : new ArrayList<Object>(node.getSiblings())) {
            container.appendSibling(transform((IChatComponent) sibling, token, item, budget));
        }
        return container;
    }

    private static IChatComponent transformTranslation(ChatComponentTranslation node, String token, ItemSnapshot item,
                                                       Budget budget) {
        Object[] args = node.getFormatArgs();
        Object[] rebuilt = new Object[args.length];
        boolean changed = false;
        for (int i = 0; i < args.length; i++) {
            rebuilt[i] = args[i];
            if (args[i] instanceof IChatComponent) {
                IChatComponent replaced = transform((IChatComponent) args[i], token, item, budget);
                if (replaced != args[i]) {
                    rebuilt[i] = replaced;
                    changed = true;
                }
            }
        }
        transformSiblings(node, token, item, budget);
        if (!changed) {
            return node;
        }
        // Arguments are parsed into the component the first time it is read, so build a new one instead of editing.
        ChatComponentTranslation copy = new ChatComponentTranslation(node.getKey(), rebuilt);
        copy.setChatStyle(node.getChatStyle().createShallowCopy());
        for (Object sibling : node.getSiblings()) {
            copy.appendSibling((IChatComponent) sibling);
        }
        return copy;
    }

    private static void transformSiblings(IChatComponent node, String token, ItemSnapshot item, Budget budget) {
        @SuppressWarnings("unchecked")
        List<Object> siblings = node.getSiblings();
        for (int i = 0; i < siblings.size(); i++) {
            IChatComponent sibling = (IChatComponent) siblings.get(i);
            IChatComponent replaced = transform(sibling, token, item, budget);
            if (replaced != sibling) {
                replaced.getChatStyle().setParentStyle(node.getChatStyle());
                siblings.set(i, replaced);
            }
        }
    }

    // ------------------------------------------------------------------ the item itself

    /** One item with a budget of its own: for callers that show a single item. */
    static IChatComponent itemComponent(ItemSnapshot item) {
        return itemComponent(item, new Budget());
    }

    /**
     * {@code [Diamond Sword]} in the item's rarity color; hovering it shows the game's own item tooltip when the
     * line's budget allows sending the item's data, a plain-text tooltip when only that fits, and nothing otherwise.
     */
    private static IChatComponent itemComponent(ItemSnapshot item, Budget budget) {
        String name = TextUtil.stripFormatting(item.name());
        IChatComponent component = new ChatComponentText("[" + name + (item.count() > 1 ? " x" + item.count() : "") + "]");
        component.getChatStyle().setColor(EnumChatFormatting.valueOf(item.rarityColor().name()));

        String payload = item.hoverPayload();
        if (!payload.isEmpty()) {
            int cost = jsonLength(payload) + OVERHEAD;
            if (cost <= budget.remaining) {
                budget.remaining -= cost;
                component.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                    new ChatComponentText(payload)));
                return component;
            }
        }
        if (!item.tooltip().isEmpty()) {
            // Section-sign codes are understood by chat text as they are, so the lines can be used verbatim.
            String text = TextUtil.truncate(joined(item.tooltip()), MAX_TEXT_TOOLTIP);
            int cost = jsonLength(text) + OVERHEAD;
            if (cost <= budget.remaining) {
                budget.remaining -= cost;
                component.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new ChatComponentText(text)));
            }
        }
        return component;
    }

    /**
     * How long a string is once it is written as JSON by the game's serializer: quotes and backslashes are escaped, and
     * Gson's HTML-safe mode turns {@code < > & = '} into six character unicode escapes. Errs on the long side.
     */
    static int jsonLength(String text) {
        int length = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                length += 2;
            } else if (c == '<' || c == '>' || c == '&' || c == '=' || c == '\'' || c < ' ' || c == '§' || c > '~') {
                length += 6;
            } else {
                length += 1;
            }
        }
        return length;
    }

    private static String joined(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }
}
