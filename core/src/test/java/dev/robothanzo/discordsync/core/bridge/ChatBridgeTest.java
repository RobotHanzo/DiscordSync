package dev.robothanzo.discordsync.core.bridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.DiscordMessage;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.discord.WebhookClient;
import dev.robothanzo.discordsync.core.link.LinkStore;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatBridgeTest {

    private static final String CHANNEL = "555555555555555555";
    private static final String WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/abc-DEF_123";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private DiscordGateway gateway;
    private FakeHttp http;
    private WebhookClient webhooks;
    private LinkStore links;
    private ChatBridge bridge;
    private FakePlayer steve;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        config.set(Options.CHAT_CHANNEL, CHANNEL);
        platform = new FakePlatform(dir);
        gateway = mock(DiscordGateway.class);
        when(gateway.isConnected()).thenReturn(true);
        when(gateway.sendMessage(anyString(), any(OutgoingMessage.class)))
            .thenReturn(CompletableFuture.<Void>completedFuture(null));
        http = new FakeHttp();
        webhooks = new WebhookClient(http, platform.log);
        links = new LinkStore(dir.resolve("links.json"), platform.log);
        links.load();
        bridge = new ChatBridge(platform, config, gateway, webhooks, links);
        steve = platform.addPlayer("Steve", UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"));
    }

    @AfterEach
    void tearDown() {
        webhooks.shutdown();
    }

    private OutgoingMessage sentToDiscord() {
        ArgumentCaptor<OutgoingMessage> captor = ArgumentCaptor.forClass(OutgoingMessage.class);
        verify(gateway).sendMessage(eq(CHANNEL), captor.capture());
        return captor.getValue();
    }

    private DiscordMessage discord(String content) {
        return new DiscordMessage(CHANNEL, "111111111111111111", "Alex", "alex_dc", false, false, false, content,
            Collections.<DiscordMessage.Attachment>emptyList(), null);
    }

    private DiscordMessage discord(String channel, boolean bot, boolean webhook, boolean self, String content) {
        return new DiscordMessage(channel, "111111111111111111", "Alex", "alex_dc", bot, webhook, self, content,
            Collections.<DiscordMessage.Attachment>emptyList(), null);
    }

    // ================================================================== Minecraft -> Discord

    @Test
    void sendsThroughTheWebhookWithTheHeadAndNameOfThePlayer() throws Exception {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();

        bridge.onMinecraftChat(steve, "hello §cworld");

        http.awaitRequests(1);
        assertThat(http.requests.get(0).url).isEqualTo(WEBHOOK);
        JsonNode body = JSON.readTree(http.requests.get(0).json);
        assertThat(body.get("username").asText()).isEqualTo("Steve");
        assertThat(body.get("content").asText()).isEqualTo("hello world");
        assertThat(body.get("avatar_url").asText())
            .isEqualTo("https://mc-heads.net/avatar/069a79f444e94726a5befca90e38aaf5/128");
        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
    }

    @Test
    void offlineModePlayersGetTheirHeadByName() throws Exception {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();
        FakePlayer cracked = platform.addPlayer("Crackedplayer");

        bridge.onMinecraftChat(cracked, "hi");

        http.awaitRequests(1);
        assertThat(JSON.readTree(http.requests.get(0).json).get("avatar_url").asText())
            .isEqualTo("https://mc-heads.net/avatar/Crackedplayer/128");
    }

    @Test
    void theUsernameAndAvatarFormatsAreConfigurable() throws Exception {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        config.set(Options.WEBHOOK_USERNAME, "[MC] {player}");
        config.set(Options.WEBHOOK_AVATAR, "https://crafatar.com/avatars/{uuid}?overlay");
        bridge.refreshWebhook().join();

        bridge.onMinecraftChat(steve, "hi");

        http.awaitRequests(1);
        JsonNode body = JSON.readTree(http.requests.get(0).json);
        assertThat(body.get("username").asText()).isEqualTo("[MC] Steve");
        assertThat(body.get("avatar_url").asText())
            .isEqualTo("https://crafatar.com/avatars/069a79f4-44e9-4726-a5be-fca90e38aaf5?overlay");
    }

    @Test
    void sendsAsTheBotWhenTheWebhookIsDisabled() {
        config.set(Options.WEBHOOK_ENABLED, false);

        bridge.onMinecraftChat(steve, "hello");

        assertThat(sentToDiscord().content()).isEqualTo("**Steve** » hello");
        assertThat(http.requests).isEmpty();
    }

    @Test
    void sendsAsTheBotWhenNoWebhookIsAvailable() {
        config.set(Options.WEBHOOK_AUTO_CREATE, false);
        bridge.refreshWebhook().join();

        bridge.onMinecraftChat(steve, "hello");

        assertThat(sentToDiscord().content()).isEqualTo("**Steve** » hello");
    }

    @Test
    void nothingIsSentWhenTheDirectionIsOffOrThereIsNoChannelOrDiscordIsDown() {
        config.set(Options.MC_TO_DISCORD, false);
        bridge.onMinecraftChat(steve, "a");
        config.set(Options.MC_TO_DISCORD, true);
        config.set(Options.CHAT_CHANNEL, "");
        bridge.onMinecraftChat(steve, "b");
        config.set(Options.CHAT_CHANNEL, CHANNEL);
        when(gateway.isConnected()).thenReturn(false);
        bridge.onMinecraftChat(steve, "c");

        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
        assertThat(http.requests).isEmpty();
    }

    @Test
    void messagesThatAreEmptyAfterStrippingFormattingAreDropped() {
        config.set(Options.WEBHOOK_ENABLED, false);

        bridge.onMinecraftChat(steve, "§c§l  ");

        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
    }

    @Test
    void markdownCanBeEscaped() {
        config.set(Options.WEBHOOK_ENABLED, false);
        config.set(Options.ESCAPE_MARKDOWN, true);

        bridge.onMinecraftChat(steve, "**not bold** _nor italic_");

        assertThat(sentToDiscord().content()).isEqualTo("**Steve** » \\*\\*not bold\\*\\* \\_nor italic\\_");
    }

    @Test
    void mentioningALinkedPlayerPingsTheirDiscordAccountAndNobodyElse() {
        config.set(Options.WEBHOOK_ENABLED, false);
        links.put(new LinkedAccount(UUID.randomUUID(), "Alex", "111111111111111111", 1L));

        bridge.onMinecraftChat(steve, "hey @alex and @Nobody and @everyone and @here");

        OutgoingMessage sent = sentToDiscord();
        assertThat(sent.content()).isEqualTo("**Steve** » hey <@111111111111111111> and @Nobody and @everyone and @here");
        assertThat(sent.mentionUserIds()).containsExactly("111111111111111111");
    }

    @Test
    void mentionResolutionCanBeDisabled() {
        config.set(Options.WEBHOOK_ENABLED, false);
        config.set(Options.RESOLVE_MENTIONS, false);
        links.put(new LinkedAccount(UUID.randomUUID(), "Alex", "111111111111111111", 1L));

        bridge.onMinecraftChat(steve, "hey @Alex");

        assertThat(sentToDiscord().content()).contains("@Alex").doesNotContain("<@");
        assertThat(sentToDiscord().mentionUserIds()).isEmpty();
    }

    @Test
    void aSingleMessageCannotMassPing() {
        config.set(Options.WEBHOOK_ENABLED, false);
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < 9; i++) {
            String name = "Player" + i;
            names.add("@" + name);
            links.put(new LinkedAccount(UUID.randomUUID(), name, "10000000000000000" + i, 1L));
        }

        bridge.onMinecraftChat(steve, String.join(" ", names));

        assertThat(sentToDiscord().mentionUserIds()).hasSize(5);
    }

    @Test
    void webhookMessagesCarryResolvedMentionsToo() throws Exception {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();
        links.put(new LinkedAccount(UUID.randomUUID(), "Alex", "111111111111111111", 1L));

        bridge.onMinecraftChat(steve, "hi @Alex");

        http.awaitRequests(1);
        JsonNode mentions = JSON.readTree(http.requests.get(0).json).get("allowed_mentions");
        assertThat(mentions.get("parse")).isEmpty();
        assertThat(mentions.get("users").get(0).asText()).isEqualTo("111111111111111111");
    }

    @Test
    void aBrokenWebhookFallsBackToTheBotSoNoChatIsLost() throws Exception {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();
        http.status = 404;
        http.responseBody = "{\"message\":\"Unknown Webhook\"}";

        bridge.onMinecraftChat(steve, "important message");

        http.awaitRequests(1);
        awaitBotMessage();
        assertThat(sentToDiscord().content()).isEqualTo("**Steve** » important message");
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("Webhook delivery failed"));
    }

    private void awaitBotMessage() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            try {
                verify(gateway).sendMessage(eq(CHANNEL), any(OutgoingMessage.class));
                return;
            } catch (AssertionError notYet) {
                Thread.sleep(20);
            }
        }
    }

    // ------------------------------------------------------------------ webhook discovery

    @Test
    void aConfiguredWebhookUrlIsUsedAsIs() {
        config.set(Options.WEBHOOK_URL, WEBHOOK);

        bridge.refreshWebhook().join();

        assertThat(bridge.webhookUrl()).isEqualTo(WEBHOOK);
        verify(gateway, never()).resolveWebhook(anyString(), anyString(), anyBoolean());
    }

    @Test
    void aWebhookUrlThatIsNotDiscordsIsRejected() {
        config.set(Options.WEBHOOK_URL, "https://evil.example.com/steal/your/chat");

        bridge.refreshWebhook().join();

        assertThat(bridge.webhookUrl()).isEmpty();
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("not a valid Discord webhook URL"));
    }

    @Test
    void variousRealDiscordHostsAreAccepted() {
        for (String host : new String[] {"discord.com", "discordapp.com", "canary.discord.com", "ptb.discord.com"}) {
            config.set(Options.WEBHOOK_URL, "https://" + host + "/api/webhooks/123456789012345678/Tok_en-1");
            bridge.refreshWebhook().join();
            assertThat(bridge.webhookUrl()).as(host).isNotEmpty();
        }
        config.set(Options.WEBHOOK_URL, "https://discord.com/api/v10/webhooks/123456789012345678/Tok_en-1");
        bridge.refreshWebhook().join();
        assertThat(bridge.webhookUrl()).as("versioned path").isNotEmpty();
    }

    @Test
    void withNoUrlTheBotFindsOrCreatesAWebhookInTheChatChannel() {
        when(gateway.resolveWebhook(CHANNEL, "DiscordSync", true))
            .thenReturn(CompletableFuture.completedFuture(Optional.of(WEBHOOK)));

        bridge.refreshWebhook().join();

        assertThat(bridge.webhookUrl()).isEqualTo(WEBHOOK);
    }

    @Test
    void failingToCreateAWebhookExplainsWhatPermissionIsNeeded() {
        CompletableFuture<Optional<String>> failed = new CompletableFuture<Optional<String>>();
        failed.completeExceptionally(new RuntimeException("Missing Permissions"));
        when(gateway.resolveWebhook(anyString(), anyString(), anyBoolean())).thenReturn(failed);

        bridge.refreshWebhook().join();

        assertThat(bridge.webhookUrl()).isEmpty();
        assertThat(platform.log.warnings).anyMatch(w -> w.contains("Manage Webhooks") && w.contains("Missing Permissions"));
    }

    @Test
    void disablingTheWebhookClearsIt() {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();
        config.set(Options.WEBHOOK_ENABLED, false);

        bridge.refreshWebhook().join();

        assertThat(bridge.webhookUrl()).isEmpty();
    }

    // ================================================================== Discord -> Minecraft

    @Test
    void relaysADiscordMessageToTheGame() {
        bridge.onDiscordMessage(discord("hello from discord"));

        assertThat(platform.broadcastTexts()).containsExactly("[Discord] Alex: hello from discord");
        McText message = platform.broadcasts.get(0);
        assertThat(message.children().get(0).color()).isEqualTo(McColor.BLUE);
    }

    @Test
    void ignoresMessagesFromOtherChannels() {
        bridge.onDiscordMessage(discord("999999999999999999", false, false, false, "elsewhere"));

        assertThat(platform.broadcasts).isEmpty();
    }

    @Test
    void neverEchoesItsOwnOrWebhookMessagesEvenWhenBotsAreAllowed() {
        config.set(Options.IGNORE_BOTS, false);

        bridge.onDiscordMessage(discord(CHANNEL, true, false, true, "my own message"));
        bridge.onDiscordMessage(discord(CHANNEL, true, true, false, "a webhook message (probably ours)"));

        assertThat(platform.broadcasts).isEmpty();
    }

    @Test
    void otherBotsAreIgnoredUnlessAllowed() {
        bridge.onDiscordMessage(discord(CHANNEL, true, false, false, "beep"));
        assertThat(platform.broadcasts).isEmpty();

        config.set(Options.IGNORE_BOTS, false);
        bridge.onDiscordMessage(discord(CHANNEL, true, false, false, "boop"));
        assertThat(platform.broadcastTexts()).containsExactly("[Discord] Alex: boop");
    }

    @Test
    void thisDirectionCanBeTurnedOff() {
        config.set(Options.DISCORD_TO_MC, false);

        bridge.onDiscordMessage(discord("hi"));

        assertThat(platform.broadcasts).isEmpty();
    }

    @Test
    void discordUsersCannotInjectFormattingIntoTheServerChat() {
        bridge.onDiscordMessage(discord("§c§lFAKE SERVER MESSAGE §4&4"));

        McText message = platform.broadcasts.get(0);
        McText body = message.children().get(message.children().size() - 1);
        assertThat(body.text()).isEqualTo("FAKE SERVER MESSAGE &4");
        assertThat(body.color()).as("still the template's white, not red").isEqualTo(McColor.WHITE);
        assertThat(body.isBold()).isFalse();
    }

    @Test
    void authorNamesCannotInjectFormattingEither() {
        DiscordMessage message = new DiscordMessage(CHANNEL, "1", "§cEvil§r", "u", false, false, false, "hi",
            Collections.<DiscordMessage.Attachment>emptyList(), null);

        bridge.onDiscordMessage(message);

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Evil: hi");
    }

    @Test
    void longMessagesAreCutAtTheConfiguredLength() {
        config.set(Options.MAX_LENGTH, 20);

        bridge.onDiscordMessage(discord("abcdefghijklmnopqrstuvwxyz0123456789"));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: abcdefghijklmnopqrs…");
    }

    @Test
    void multiLineMessagesBecomeOneLine() {
        bridge.onDiscordMessage(discord("line one\n\nline two\n   line three"));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: line one line two line three");
    }

    @Test
    void attachmentsBecomeClickableLinks() {
        DiscordMessage message = new DiscordMessage(CHANNEL, "1", "Alex", "alex", false, false, false, "look",
            java.util.Arrays.asList(new DiscordMessage.Attachment("cat.png", "https://cdn.discordapp.com/a/cat.png"),
                new DiscordMessage.Attachment("bad.exe", "http://insecure.example/bad.exe")), null);

        bridge.onDiscordMessage(message);

        McText broadcast = platform.broadcasts.get(0);
        assertThat(broadcast.toPlain()).isEqualTo("[Discord] Alex: look [cat.png]");
        McText link = broadcast.children().get(broadcast.children().size() - 1);
        assertThat(link.clickAction()).isEqualTo(McText.ClickAction.OPEN_URL);
        assertThat(link.clickValue()).isEqualTo("https://cdn.discordapp.com/a/cat.png");
    }

    @Test
    void attachmentsCanBeHidden() {
        config.set(Options.SHOW_ATTACHMENTS, false);
        DiscordMessage message = new DiscordMessage(CHANNEL, "1", "Alex", "alex", false, false, false, "look",
            Collections.singletonList(new DiscordMessage.Attachment("cat.png", "https://cdn.discordapp.com/a/cat.png")), null);

        bridge.onDiscordMessage(message);

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: look");
    }

    @Test
    void anAttachmentOnlyMessageIsStillRelayed() {
        DiscordMessage message = new DiscordMessage(CHANNEL, "1", "Alex", "alex", false, false, false, "",
            Collections.singletonList(new DiscordMessage.Attachment("cat.png", "https://cdn.discordapp.com/a/cat.png")), null);

        bridge.onDiscordMessage(message);

        assertThat(platform.broadcastTexts().get(0)).contains("[cat.png]");
    }

    @Test
    void emptyMessagesAreDropped() {
        bridge.onDiscordMessage(discord("   \n  "));

        assertThat(platform.broadcasts).isEmpty();
    }

    private DiscordMessage special(String content, boolean forwarded, List<DiscordMessage.Attachment> attachments,
                                   String... extras) {
        return new DiscordMessage(CHANNEL, "1", "Alex", "alex", false, false, false, content, attachments, null,
            forwarded, java.util.Arrays.asList(extras));
    }

    @Test
    void aForwardedMessageShowsItsTextAndSaysItWasForwarded() {
        bridge.onDiscordMessage(special("look at this", true, Collections.<DiscordMessage.Attachment>emptyList()));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: (Forwarded) look at this");
    }

    @Test
    void aForwardedAttachmentAloneIsStillRelayed() {
        bridge.onDiscordMessage(special("", true, Collections.singletonList(
            new DiscordMessage.Attachment("cat.png", "https://cdn.discordapp.com/a/cat.png"))));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: (Forwarded) [cat.png]");
    }

    @Test
    void aForwardWithNothingToShowIsDropped() {
        bridge.onDiscordMessage(special("  ", true, Collections.<DiscordMessage.Attachment>emptyList()));

        assertThat(platform.broadcasts).isEmpty();
    }

    @Test
    void forwardsAreLabelledEvenWhenReplyLabelsAreOff() {
        config.set(Options.SHOW_REPLIES, false);

        bridge.onDiscordMessage(special("hello", true, Collections.<DiscordMessage.Attachment>emptyList()));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: (Forwarded) hello");
    }

    @Test
    void stickersPollsAndEmbedsAreShownAsGreyNotes() {
        bridge.onDiscordMessage(special("", false, Collections.<DiscordMessage.Attachment>emptyList(),
            "[Sticker: Wave]", "[Poll] Pizza? (Yes / No)"));

        McText broadcast = platform.broadcasts.get(0);
        assertThat(broadcast.toPlain()).isEqualTo("[Discord] Alex: [Sticker: Wave] [Poll] Pizza? (Yes / No)");
        McText note = broadcast.children().get(broadcast.children().size() - 2);
        assertThat(note.text()).isEqualTo("[Sticker: Wave]");
        assertThat(note.color()).isEqualTo(McColor.GRAY);
        assertThat(note.isItalic()).isTrue();
    }

    @Test
    void notesFollowTheMessageText() {
        bridge.onDiscordMessage(special("vote!", false, Collections.<DiscordMessage.Attachment>emptyList(),
            "[Poll] Pizza? (Yes / No)"));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: vote! [Poll] Pizza? (Yes / No)");
    }

    @Test
    void anExtraNoteCannotInjectFormattingOrFloodChat() {
        StringBuilder note = new StringBuilder("[Embed] §cred ");
        for (int i = 0; i < 100; i++) {
            note.append("word ");
        }

        bridge.onDiscordMessage(special("hi", false, Collections.<DiscordMessage.Attachment>emptyList(),
            note.toString()));

        String shown = platform.broadcastTexts().get(0);
        assertThat(shown).doesNotContain("§").endsWith("…");
        assertThat(shown.length()).isLessThanOrEqualTo("[Discord] Alex: hi ".length() + 200);
    }

    @Test
    void repliesShowWhoTheyAnswer() {
        DiscordMessage reply = new DiscordMessage(CHANNEL, "1", "Alex", "alex", false, false, false, "agreed",
            Collections.<DiscordMessage.Attachment>emptyList(), "Steve");

        bridge.onDiscordMessage(reply);
        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: (↪ Steve) agreed");

        platform.broadcasts.clear();
        config.set(Options.SHOW_REPLIES, false);
        bridge.onDiscordMessage(reply);
        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: agreed");
    }

    @Test
    void theFormatIsConfigurableAndKnowsTheLinkedMinecraftName() {
        links.put(new LinkedAccount(UUID.randomUUID(), "AlexInGame", "111111111111111111", 1L));
        config.set(Options.DISCORD_FORMAT, "&a<{author}/{minecraft-name}/{username}> &f{message}");

        bridge.onDiscordMessage(discord("hi"));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("<Alex/AlexInGame/alex_dc> hi");
    }

    @Test
    void theMinecraftNamePlaceholderIsEmptyForUnlinkedUsers() {
        config.set(Options.DISCORD_FORMAT, "[{minecraft-name}] {message}");

        bridge.onDiscordMessage(discord("hi"));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[] hi");
    }
}
