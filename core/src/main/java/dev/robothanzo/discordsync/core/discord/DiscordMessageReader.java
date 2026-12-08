package dev.robothanzo.discordsync.core.discord;

import net.dv8tion.jda.api.entities.EmbedType;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Mentions;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.MessageReference;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;
import net.dv8tion.jda.api.entities.messages.MessagePoll;
import net.dv8tion.jda.api.entities.messages.MessageSnapshot;
import net.dv8tion.jda.api.entities.sticker.StickerItem;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces a JDA {@link Message} to the {@link DiscordMessage} the bridge works with.
 *
 * <p>Plain chat is just {@link Message#getContentDisplay()} plus attachments, but Discord has messages whose text
 * lives elsewhere and that would otherwise arrive as nothing at all: a <em>forward</em> is an empty message that
 * carries a snapshot of the original, and stickers, polls and embeds are not text. Those are folded in here.
 */
final class DiscordMessageReader {

    private DiscordMessageReader() {
    }

    /** @param self whether the author is this very bot */
    static DiscordMessage read(Message message, boolean self) {
        User author = message.getAuthor();
        Member member = message.getMember();

        List<DiscordMessage.Attachment> attachments = new ArrayList<DiscordMessage.Attachment>();
        List<String> extras = new ArrayList<String>();
        addAttachments(attachments, message.getAttachments());
        addExtras(extras, message.getStickers(), message.getPoll(), message.getEmbeds());

        List<String> texts = new ArrayList<String>();
        texts.add(message.getContentDisplay());

        MessageReference reference = message.getMessageReference();
        boolean forwarded = reference != null && reference.getType() == MessageReference.MessageReferenceType.FORWARD;
        String replyTo = null;
        if (forwarded) {
            Guild guild = message.isFromGuild() ? message.getGuild() : null;
            for (MessageSnapshot snapshot : message.getMessageSnapshots()) {
                texts.add(displayContent(snapshot, guild));
                addAttachments(attachments, snapshot.getAttachments());
                addExtras(extras, snapshot.getStickers(), null, snapshot.getEmbeds());
            }
        } else {
            // A reply carries the message it answers; a forward's reference points at the original and is not one.
            Message referenced = message.getReferencedMessage();
            if (referenced != null) {
                Member refMember = referenced.getMember();
                replyTo = refMember != null ? refMember.getEffectiveName() : referenced.getAuthor().getEffectiveName();
            }
        }

        return new DiscordMessage(
            message.getChannelId(),
            author.getId(),
            member != null ? member.getEffectiveName() : author.getEffectiveName(),
            author.getName(),
            author.isBot(),
            message.isWebhookMessage(),
            self,
            join(texts),
            attachments,
            replyTo,
            forwarded,
            extras);
    }

    private static void addAttachments(List<DiscordMessage.Attachment> out, List<Message.Attachment> attachments) {
        for (Message.Attachment attachment : attachments) {
            out.add(new DiscordMessage.Attachment(attachment.getFileName(), attachment.getUrl(),
                attachment.getContentType(), attachment.getSize()));
        }
    }

    private static void addExtras(List<String> out, List<StickerItem> stickers, MessagePoll poll,
                                  List<MessageEmbed> embeds) {
        for (StickerItem sticker : stickers) {
            out.add("[Sticker: " + sticker.getName() + "]");
        }
        if (poll != null) {
            List<String> answers = new ArrayList<String>();
            for (MessagePoll.Answer answer : poll.getAnswers()) {
                answers.add(answer.getText());
            }
            out.add("[Poll] " + poll.getQuestion().getText() + " (" + join(answers, " / ") + ")");
        }
        for (MessageEmbed embed : embeds) {
            // Only embeds somebody wrote. Link previews (article, image, video...) just repeat a URL that is already
            // in the text, and poll results / auto-moderation embeds are Discord's own bookkeeping.
            if (embed.getType() != EmbedType.RICH) {
                continue;
            }
            String title = embed.getTitle();
            String description = embed.getDescription();
            boolean hasTitle = title != null && !title.trim().isEmpty();
            boolean hasDescription = description != null && !description.trim().isEmpty();
            if (hasTitle && hasDescription) {
                out.add("[Embed] " + title + ": " + description);
            } else if (hasTitle || hasDescription) {
                out.add("[Embed] " + (hasTitle ? title : description));
            }
        }
    }

    /**
     * The text of a forwarded message with mentions and emoji turned into readable names, the way
     * {@link Message#getContentDisplay()} does it. (JDA offers no such method for a snapshot.)
     */
    static String displayContent(MessageSnapshot snapshot, Guild guild) {
        String text = snapshot.getContentRaw();
        Mentions mentions = snapshot.getMentions();
        for (User user : mentions.getUsers()) {
            Member member = guild == null ? null : guild.getMember(user);
            String name = member != null ? member.getEffectiveName() : user.getName();
            text = text.replaceAll("<@!?" + Pattern.quote(user.getId()) + '>', '@' + Matcher.quoteReplacement(name));
        }
        for (CustomEmoji emoji : mentions.getCustomEmojis()) {
            text = text.replace(emoji.getAsMention(), ":" + emoji.getName() + ":");
        }
        for (GuildChannel channel : mentions.getChannels()) {
            text = text.replace(channel.getAsMention(), '#' + channel.getName());
        }
        for (Role role : mentions.getRoles()) {
            text = text.replace(role.getAsMention(), '@' + role.getName());
        }
        return text;
    }

    private static String join(List<String> texts) {
        return join(texts, " ");
    }

    /** Joins the parts that are not blank. */
    private static String join(List<String> parts, String separator) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.trim().isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(separator);
            }
            out.append(part);
        }
        return out.toString();
    }
}
