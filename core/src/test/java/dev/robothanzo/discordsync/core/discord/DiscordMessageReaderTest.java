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
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;
import net.dv8tion.jda.api.entities.messages.MessagePoll;
import net.dv8tion.jda.api.entities.messages.MessageSnapshot;
import net.dv8tion.jda.api.entities.sticker.StickerItem;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The JDA side of the bridge: what Discord sends for forwards, stickers, polls and embeds. */
class DiscordMessageReaderTest {

    private static User user(String id, String name) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.getName()).thenReturn(name);
        when(user.getEffectiveName()).thenReturn(name);
        return user;
    }

    /** A guild chat message from "alex" with the given text and nothing else. */
    private static Message message(String content) {
        Message message = mock(Message.class);
        doReturn(user("1", "alex")).when(message).getAuthor();
        when(message.getChannelId()).thenReturn("555");
        when(message.getContentDisplay()).thenReturn(content);
        when(message.isFromGuild()).thenReturn(true);
        return message;
    }

    private static MessageReference reference(MessageReference.MessageReferenceType type) {
        MessageReference reference = mock(MessageReference.class);
        when(reference.getType()).thenReturn(type);
        return reference;
    }

    private static MessageSnapshot snapshot(String raw) {
        MessageSnapshot snapshot = mock(MessageSnapshot.class);
        when(snapshot.getContentRaw()).thenReturn(raw);
        when(snapshot.getMentions()).thenReturn(mock(Mentions.class));
        return snapshot;
    }

    private static Message.Attachment attachment(String name) {
        Message.Attachment attachment = mock(Message.Attachment.class);
        when(attachment.getFileName()).thenReturn(name);
        when(attachment.getUrl()).thenReturn("https://cdn.discordapp.com/" + name);
        when(attachment.getContentType()).thenReturn("image/png");
        when(attachment.getSize()).thenReturn(10);
        return attachment;
    }

    private static StickerItem sticker(String name) {
        StickerItem sticker = mock(StickerItem.class);
        when(sticker.getName()).thenReturn(name);
        return sticker;
    }

    private static MessageEmbed embed(EmbedType type, String title, String description) {
        MessageEmbed embed = mock(MessageEmbed.class);
        when(embed.getType()).thenReturn(type);
        when(embed.getTitle()).thenReturn(title);
        when(embed.getDescription()).thenReturn(description);
        return embed;
    }

    private static void forwardOf(Message message, MessageSnapshot... snapshots) {
        doReturn(reference(MessageReference.MessageReferenceType.FORWARD)).when(message).getMessageReference();
        when(message.getMessageSnapshots()).thenReturn(Arrays.asList(snapshots));
    }

    // ------------------------------------------------------------------ plain messages

    @Test
    void aPlainMessageKeepsItsTextAndAttachments() {
        Message message = message("hello @Bob");
        doReturn(Collections.singletonList(attachment("cat.png"))).when(message).getAttachments();

        DiscordMessage read = DiscordMessageReader.read(message, false);

        assertThat(read.content()).isEqualTo("hello @Bob");
        assertThat(read.channelId()).isEqualTo("555");
        assertThat(read.authorName()).isEqualTo("alex");
        assertThat(read.isForwarded()).isFalse();
        assertThat(read.extras()).isEmpty();
        assertThat(read.replyToName()).isNull();
        assertThat(read.attachments()).hasSize(1);
        assertThat(read.attachments().get(0).name()).isEqualTo("cat.png");
        assertThat(read.attachments().get(0).contentType()).isEqualTo("image/png");
    }

    @Test
    void theSelfFlagIsPassedThrough() {
        assertThat(DiscordMessageReader.read(message("x"), true).isSelf()).isTrue();
        assertThat(DiscordMessageReader.read(message("x"), false).isSelf()).isFalse();
    }

    @Test
    void aReplyNamesTheAuthorItAnswers() {
        Message message = message("agreed");
        doReturn(reference(MessageReference.MessageReferenceType.DEFAULT)).when(message).getMessageReference();
        Message original = message("original");
        Member originalAuthor = mock(Member.class);
        when(originalAuthor.getEffectiveName()).thenReturn("Steve");
        when(original.getMember()).thenReturn(originalAuthor);
        when(message.getReferencedMessage()).thenReturn(original);

        DiscordMessage read = DiscordMessageReader.read(message, false);

        assertThat(read.replyToName()).isEqualTo("Steve");
        assertThat(read.isForwarded()).isFalse();
    }

    // ------------------------------------------------------------------ forwards

    @Test
    void aForwardedMessageCarriesTheTextOfTheOriginal() {
        // Discord sends the forward itself empty; the words are in the snapshot.
        Message message = message("");
        forwardOf(message, snapshot("the original words"));

        DiscordMessage read = DiscordMessageReader.read(message, false);

        assertThat(read.isForwarded()).isTrue();
        assertThat(read.content()).isEqualTo("the original words");
    }

    @Test
    void aForwardIsNotMistakenForAReply() {
        Message message = message("");
        forwardOf(message, snapshot("text"));
        Message original = message("original");
        Member originalAuthor = mock(Member.class);
        when(originalAuthor.getEffectiveName()).thenReturn("Steve");
        when(original.getMember()).thenReturn(originalAuthor);
        when(message.getReferencedMessage()).thenReturn(original);

        assertThat(DiscordMessageReader.read(message, false).replyToName()).isNull();
    }

    @Test
    void aForwardedMessageBringsItsAttachmentsStickersAndEmbeds() {
        MessageSnapshot snapshot = snapshot("");
        doReturn(Collections.singletonList(attachment("cat.png"))).when(snapshot).getAttachments();
        doReturn(Collections.singletonList(sticker("Wave"))).when(snapshot).getStickers();
        doReturn(Collections.singletonList(embed(EmbedType.RICH, "News", "It happened"))).when(snapshot).getEmbeds();
        Message message = message("");
        forwardOf(message, snapshot);

        DiscordMessage read = DiscordMessageReader.read(message, false);

        assertThat(read.content()).isEmpty();
        assertThat(read.attachments()).extracting(DiscordMessage.Attachment::name).containsExactly("cat.png");
        assertThat(read.extras()).containsExactly("[Sticker: Wave]", "[Embed] News: It happened");
    }

    @Test
    void aForwardKeepsTheMessagesOwnPartsToo() {
        Message message = message("my words");
        doReturn(Collections.singletonList(sticker("Mine"))).when(message).getStickers();
        MessageSnapshot snapshot = snapshot("their words");
        doReturn(Collections.singletonList(sticker("Theirs"))).when(snapshot).getStickers();
        forwardOf(message, snapshot);

        DiscordMessage read = DiscordMessageReader.read(message, false);

        assertThat(read.content()).isEqualTo("my words their words");
        assertThat(read.extras()).containsExactly("[Sticker: Mine]", "[Sticker: Theirs]");
    }

    @Test
    void severalSnapshotsAreJoinedInOrder() {
        Message message = message("");
        forwardOf(message, snapshot("first"), snapshot("second"));

        assertThat(DiscordMessageReader.read(message, false).content()).isEqualTo("first second");
    }

    @Test
    void mentionsInAForwardAreResolvedToNamesLikeInNormalMessages() {
        User bob = user("42", "bob_dc");
        Member bobInGuild = mock(Member.class);
        when(bobInGuild.getEffectiveName()).thenReturn("Bobby");
        Guild guild = mock(Guild.class);
        when(guild.getMember(bob)).thenReturn(bobInGuild);

        User stranger = user("43", "carol");

        CustomEmoji emoji = mock(CustomEmoji.class);
        when(emoji.getAsMention()).thenReturn("<:wave:9>");
        when(emoji.getName()).thenReturn("wave");
        Role role = mock(Role.class);
        when(role.getAsMention()).thenReturn("<@&7>");
        when(role.getName()).thenReturn("Mods");

        Mentions mentions = mock(Mentions.class);
        when(mentions.getUsers()).thenReturn(Arrays.asList(bob, stranger));
        when(mentions.getCustomEmojis()).thenReturn(Collections.singletonList(emoji));
        when(mentions.getRoles()).thenReturn(Collections.singletonList(role));
        MessageSnapshot snapshot = snapshot("hi <@42> and <@!43> <:wave:9> <@&7>");
        when(snapshot.getMentions()).thenReturn(mentions);

        assertThat(DiscordMessageReader.displayContent(snapshot, guild)).isEqualTo("hi @Bobby and @carol :wave: @Mods");
    }

    @Test
    void mentionsInAForwardFromAnotherServerFallBackToUsernames() {
        User bob = user("42", "bob_dc");
        Mentions mentions = mock(Mentions.class);
        when(mentions.getUsers()).thenReturn(Collections.singletonList(bob));
        MessageSnapshot snapshot = snapshot("ping <@42>");
        when(snapshot.getMentions()).thenReturn(mentions);

        assertThat(DiscordMessageReader.displayContent(snapshot, null)).isEqualTo("ping @bob_dc");
    }

    // ------------------------------------------------------------------ non-text content

    @Test
    void stickersAreNamed() {
        Message message = message("");
        doReturn(Arrays.asList(sticker("Wave"), sticker("Hype"))).when(message).getStickers();

        assertThat(DiscordMessageReader.read(message, false).extras())
            .containsExactly("[Sticker: Wave]", "[Sticker: Hype]");
    }

    @Test
    void aPollShowsItsQuestionAndAnswers() {
        MessagePoll poll = mock(MessagePoll.class);
        when(poll.getQuestion()).thenReturn(new MessagePoll.Question("Pizza tonight?", null));
        List<MessagePoll.Answer> answers = Arrays.asList(
            new MessagePoll.Answer(1, "Yes", null, 0, false), new MessagePoll.Answer(2, "No", null, 0, false));
        when(poll.getAnswers()).thenReturn(answers);
        Message message = message("");
        when(message.getPoll()).thenReturn(poll);

        assertThat(DiscordMessageReader.read(message, false).extras())
            .containsExactly("[Poll] Pizza tonight? (Yes / No)");
    }

    @Test
    void richEmbedsAreShownButLinkPreviewsAreNot() {
        Message message = message("https://example.com");
        doReturn(Arrays.asList(
            embed(EmbedType.RICH, "Title only", null),
            embed(EmbedType.RICH, null, "Description only"),
            embed(EmbedType.RICH, " ", ""),
            embed(EmbedType.ARTICLE, "A link preview", "that repeats the URL"),
            embed(EmbedType.IMAGE, null, null))).when(message).getEmbeds();

        assertThat(DiscordMessageReader.read(message, false).extras())
            .containsExactly("[Embed] Title only", "[Embed] Description only");
    }
}
