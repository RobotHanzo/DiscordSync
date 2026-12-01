package dev.robothanzo.discordsync.core.bridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.DiscordMessage;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.discord.WebhookClient;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.image.ImageMaps;
import dev.robothanzo.discordsync.core.item.ClassicItemRenderer;
import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.ItemImages;
import dev.robothanzo.discordsync.core.item.ItemRenderOptions;
import dev.robothanzo.discordsync.core.item.ItemRenderer;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.RenderedImage;
import dev.robothanzo.discordsync.core.link.LinkStore;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.render.TextureLibrary;
import dev.robothanzo.discordsync.core.testsupport.FakeHttp;
import dev.robothanzo.discordsync.core.testsupport.FakePlatform;
import dev.robothanzo.discordsync.core.testsupport.FakePlayer;
import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import dev.robothanzo.discordsync.core.testsupport.MutableClock;
import dev.robothanzo.discordsync.core.testsupport.RecordingMaps;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The two new bridge features: sharing the held item in chat, and offering Discord images as maps. */
class ChatBridgeItemsAndImagesTest {

    private static final String CHANNEL = "555555555555555555";
    private static final String WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/abc-DEF_123";
    private static final String CAT = "https://cdn.discordapp.com/attachments/1/2/cat.png?ex=1";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path dir;

    private TestConfig config;
    private FakePlatform platform;
    private DiscordGateway gateway;
    private FakeHttp http;
    private WebhookClient webhooks;
    private AssetManager assets;
    private ItemImages itemImages;
    private ImageMaps imageMaps;
    private ChatBridge bridge;
    private FakePlayer steve;
    private RecordingMaps maps;
    private volatile CountDownLatch renderGate;

    /** The classic renderer, optionally held back until a test lets it through. */
    private final ItemSupport support = new ItemSupport() {
        @Override
        public Optional<ItemSnapshot> heldItem(PlatformPlayer player) {
            return Optional.empty();
        }

        @Override
        public ItemRenderer renderer() {
            final ItemRenderer real = new ClassicItemRenderer();
            return new ItemRenderer() {
                @Override
                public List<RenderedImage> render(ItemSnapshot item, TextureLibrary textures, ItemRenderOptions options)
                    throws IOException {
                    CountDownLatch gate = renderGate;
                    if (gate != null) {
                        try {
                            gate.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    return real.render(item, textures, options);
                }
            };
        }
    };

    @BeforeEach
    void setUp() throws Exception {
        config = new TestConfig();
        config.set(Options.CHAT_CHANNEL, CHANNEL);
        config.set(Options.ASSETS_DOWNLOAD, false);
        platform = new FakePlatform(dir);
        platform.items = support;
        platform.mods = new MemoryAssets().font().texture("minecraft:items/sword", 16, 16, 0xFFFF0000);
        maps = new RecordingMaps();
        platform.maps = maps;
        gateway = mock(DiscordGateway.class);
        when(gateway.isConnected()).thenReturn(true);
        when(gateway.sendMessage(anyString(), any(OutgoingMessage.class)))
            .thenReturn(CompletableFuture.<Void>completedFuture(null));
        http = new FakeHttp();
        webhooks = new WebhookClient(http, platform.log);
        LinkStore links = new LinkStore(dir.resolve("links.json"), platform.log);
        links.load();
        assets = new AssetManager(platform, config, http);
        assets.refresh();
        long deadline = System.currentTimeMillis() + 5000;
        while (!assets.library().isPresent() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        itemImages = new ItemImages(config, assets, platform.log);
        imageMaps = new ImageMaps(platform, config, http, new MutableClock());
        bridge = new ChatBridge(platform, config, gateway, webhooks, links, imageMaps, itemImages);
        steve = platform.addPlayer("Steve", UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"));
    }

    @AfterEach
    void tearDown() {
        itemImages.shutdown();
        imageMaps.shutdown();
        assets.shutdown();
        webhooks.shutdown();
    }

    private void useWebhook() {
        config.set(Options.WEBHOOK_URL, WEBHOOK);
        bridge.refreshWebhook().join();
    }

    private static ItemSnapshot sword() {
        return ItemSnapshot.builder("minecraft:diamond_sword", "Diamond Sword").rarityColor(McColor.AQUA)
            .tooltipLine("§bDiamond Sword").tooltipLine("§7Sharpness V")
            .icon(IconSpec.sprite(IconSpec.Layer.of("minecraft:items/sword"))).build();
    }

    private String webhookContent(int index) throws Exception {
        return JSON.readTree(http.requests.get(index).json).get("content").asText();
    }

    private OutgoingMessage botMessage() {
        ArgumentCaptor<OutgoingMessage> captor = ArgumentCaptor.forClass(OutgoingMessage.class);
        verify(gateway, timeout(5000)).sendMessage(eq(CHANNEL), captor.capture());
        return captor.getValue();
    }

    // ================================================================== [item]

    @Test
    void theTokenBecomesTheItemNameAndPicturesAreAttachedToTheWebhookMessage() throws Exception {
        useWebhook();

        bridge.onMinecraftChat(steve, "look at my [item] guys", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("look at my [Diamond Sword] guys");
        assertThat(http.requests.get(0).files).hasSize(1);
        assertThat(http.requests.get(0).files.get(0).fileName()).isEqualTo("item-tooltip.png");
        ImageCodec.Pixels picture = ImageCodec.decode(http.requests.get(0).files.get(0).data(), 0, 100_000_000);
        assertThat(picture.width()).isGreaterThan(100);
    }

    @Test
    void aStackShowsItsCountInTheText() throws Exception {
        useWebhook();
        ItemSnapshot stack = ItemSnapshot.builder("minecraft:cobblestone", "Cobblestone").count(64).tooltipLine("Cobblestone")
            .build();

        bridge.onMinecraftChat(steve, "[ITEM]", stack);

        http.awaitRequests(1);
        assertThat(webhookContent(0)).as("the token is matched without regard to case").isEqualTo("[Cobblestone x64]");
    }

    @Test
    void everyTokenInTheLineIsReplacedButThePicturesAreMadeOnce() throws Exception {
        useWebhook();

        bridge.onMinecraftChat(steve, "[item] or [item]?", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[Diamond Sword] or [Diamond Sword]?");
        assertThat(http.requests.get(0).files).hasSize(1);
    }

    @Test
    void withoutAnItemTheTokenStaysAsTyped() throws Exception {
        useWebhook();

        bridge.onMinecraftChat(steve, "my [item] is gone", null);

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("my [item] is gone");
        assertThat(http.requests.get(0).files).isEmpty();
    }

    @Test
    void aLineWithoutTheTokenIsUntouchedEvenIfTheCallerPassedAnItem() throws Exception {
        useWebhook();

        bridge.onMinecraftChat(steve, "just chatting", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("just chatting");
        assertThat(http.requests.get(0).files).isEmpty();
    }

    @Test
    void sharingCanBeSwitchedOff() throws Exception {
        useWebhook();
        config.set(Options.ITEMS_ENABLED, false);

        bridge.onMinecraftChat(steve, "[item]", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[item]");
        assertThat(http.requests.get(0).files).isEmpty();
    }

    @Test
    void theTokenIsConfigurable() throws Exception {
        useWebhook();
        config.set(Options.ITEMS_TOKEN, ":held:");

        bridge.onMinecraftChat(steve, "[item] and :HELD:", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[item] and [Diamond Sword]");
    }

    @Test
    void picturesCanBeOffWhileTheNameIsStillShared() throws Exception {
        useWebhook();
        config.set(Options.ITEMS_DISCORD_IMAGES, false);

        bridge.onMinecraftChat(steve, "[item]", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[Diamond Sword]");
        assertThat(http.requests.get(0).files).isEmpty();
    }

    @Test
    void anItemNameWithMarkdownIsEscapedWhenEscapingIsOn() throws Exception {
        useWebhook();
        config.set(Options.ESCAPE_MARKDOWN, true);
        ItemSnapshot odd = ItemSnapshot.builder("minecraft:x", "**Bold** _Sword_").tooltipLine("x").build();

        bridge.onMinecraftChat(steve, "[item]", odd);

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("\\[\\*\\*Bold\\*\\* \\_Sword\\_\\]");
    }

    @Test
    void anItemNameCannotInjectFormattingOrPings() throws Exception {
        useWebhook();
        ItemSnapshot tricky = ItemSnapshot.builder("minecraft:x", "§c@everyone§r").tooltipLine("x").build();

        bridge.onMinecraftChat(steve, "[item]", tricky);

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[@everyone]");
        assertThat(JSON.readTree(http.requests.get(0).json).get("allowed_mentions").get("parse")).isEmpty();
    }

    @Test
    void theBotPathAttachesThePicturesToo() {
        config.set(Options.WEBHOOK_ENABLED, false);

        bridge.onMinecraftChat(steve, "[item]", sword());

        OutgoingMessage sent = botMessage();
        assertThat(sent.content()).isEqualTo("**Steve** » [Diamond Sword]");
        assertThat(sent.attachments()).extracting(OutgoingMessage.Attachment::name).containsExactly("item-tooltip.png");
    }

    @Test
    void ifTheTexturesAreNotReadyTheMessageGoesOutAtOnceWithoutPictures() throws Exception {
        useWebhook();
        platform.mods = null;
        assets.refresh(); // nothing provides a font any more
        Thread.sleep(300);

        bridge.onMinecraftChat(steve, "[item]", sword());

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("[Diamond Sword]");
        assertThat(http.requests.get(0).files).isEmpty();
    }

    @Test
    void aBrokenWebhookFallsBackToTheBotAndKeepsThePictures() throws Exception {
        useWebhook();
        http.status = 404;

        bridge.onMinecraftChat(steve, "[item]", sword());

        OutgoingMessage sent = botMessage();
        assertThat(sent.content()).contains("[Diamond Sword]");
        assertThat(sent.attachments()).hasSize(1);
    }

    @Test
    void aSlowPictureNeverLetsALaterMessageOvertakeIt() throws Exception {
        useWebhook();
        renderGate = new CountDownLatch(1);

        bridge.onMinecraftChat(steve, "[item]", sword());
        bridge.onMinecraftChat(steve, "second message", null);
        Thread.sleep(250);
        assertThat(http.requests).as("both wait for the first").isEmpty();
        renderGate.countDown();

        http.awaitRequests(2);
        assertThat(webhookContent(0)).isEqualTo("[Diamond Sword]");
        assertThat(http.requests.get(0).files).hasSize(1);
        assertThat(webhookContent(1)).isEqualTo("second message");
    }

    @Test
    void theOldTwoArgumentEntryPointStillRelaysPlainChat() throws Exception {
        useWebhook();

        bridge.onMinecraftChat(steve, "hello [item]");

        http.awaitRequests(1);
        assertThat(webhookContent(0)).isEqualTo("hello [item]");
    }

    @Test
    void theLabelUsesTheItemIdWhenTheNameIsBlank() {
        ItemSnapshot nameless = ItemSnapshot.builder("mod:thing", " ").build();

        assertThat(ChatBridge.label(nameless)).isEqualTo("[mod:thing]");
    }

    // ================================================================== Discord images -> maps

    private DiscordMessage withAttachments(DiscordMessage.Attachment... attachments) {
        return new DiscordMessage(CHANNEL, "111111111111111111", "Alex", "alex_dc", false, false, false, "look",
            Arrays.asList(attachments), null);
    }

    private McText lastChild(McText message) {
        return message.children().get(message.children().size() - 1);
    }

    @Test
    void anImageGetsAMapButtonNextToItsLink() {
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 100)));

        McText message = platform.broadcasts.get(0);
        assertThat(message.toPlain()).isEqualTo("[Discord] Alex: look [cat.png] [Map]");
        McText button = lastChild(message);
        assertThat(button.clickAction()).isEqualTo(McText.ClickAction.RUN_COMMAND);
        assertThat(button.clickValue()).startsWith("/discord map ");
        assertThat(button.color()).isEqualTo(McColor.GREEN);
        assertThat(button.hover().toPlain()).contains("look at this image on a map");
    }

    @Test
    void theButtonRunsTheCommandForThatVeryImage() throws Exception {
        http.serve(CAT, ImageCodec.encodePng(new int[] {0xFFFF0000, 0xFFFF0000, 0xFFFF0000, 0xFFFF0000}, 2, 2));
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 100)));
        String id = lastChild(platform.broadcasts.get(0)).clickValue().substring("/discord map ".length());

        imageMaps.request(steve, id, message -> { });
        long deadline = System.currentTimeMillis() + 5000;
        while (maps.pixels.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }

        assertThat(maps.pixels).hasSize(1);
        assertThat(maps.names.get(0)).isEqualTo("Discord: cat.png");
        assertThat(maps.descriptions.get(0)).isEqualTo("Posted by Alex");
        assertThat(maps.recipients).containsExactly("Steve");
    }

    @Test
    void everyImageOfAMessageGetsItsOwnButtonWithItsOwnId() {
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("a.png", CAT, "image/png", 10),
            new DiscordMessage.Attachment("b.png", CAT + "2", "image/png", 10)));

        List<McText> buttons = new ArrayList<McText>();
        for (McText child : platform.broadcasts.get(0).children()) {
            if (child.clickAction() == McText.ClickAction.RUN_COMMAND) {
                buttons.add(child);
            }
        }
        assertThat(buttons).hasSize(2);
        assertThat(buttons.get(0).clickValue()).isNotEqualTo(buttons.get(1).clickValue());
    }

    @Test
    void filesThatCannotBeMapsGetNoButton() {
        bridge.onDiscordMessage(withAttachments(
            new DiscordMessage.Attachment("movie.mp4", "https://cdn.discordapp.com/movie.mp4", "video/mp4", 10),
            new DiscordMessage.Attachment("modern.webp", "https://cdn.discordapp.com/modern.webp", "image/webp", 10)));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: look [movie.mp4] [modern.webp]");
    }

    @Test
    void anImageThatIsNotOnDiscordsCdnGetsNoButton() {
        bridge.onDiscordMessage(withAttachments(
            new DiscordMessage.Attachment("cat.png", "https://evil.example.com/cat.png", "image/png", 10)));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: look [cat.png]");
    }

    @Test
    void aHugeImageGetsNoButton() {
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png",
            50L * 1024 * 1024)));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: look [cat.png]");
    }

    @Test
    void noButtonsWhenThePlatformCannotShowMapsOrTheFeatureIsOff() {
        platform.maps = null;
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 10)));
        platform.maps = maps;
        config.set(Options.IMAGES_ENABLED, false);
        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 10)));

        assertThat(platform.broadcastTexts()).containsExactly("[Discord] Alex: look [cat.png]",
            "[Discord] Alex: look [cat.png]");
    }

    @Test
    void hiddenAttachmentsAlsoHideTheButton() {
        config.set(Options.SHOW_ATTACHMENTS, false);

        bridge.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 10)));

        assertThat(platform.broadcastTexts().get(0)).isEqualTo("[Discord] Alex: look");
    }

    @Test
    void theBridgeWithoutTheNewServicesBehavesAsBefore() {
        LinkStore links = new LinkStore(dir.resolve("other-links.json"), platform.log);
        ChatBridge plain = new ChatBridge(platform, config, gateway, webhooks, links);

        config.set(Options.WEBHOOK_ENABLED, false);

        plain.onDiscordMessage(withAttachments(new DiscordMessage.Attachment("cat.png", CAT, "image/png", 10)));
        plain.onMinecraftChat(steve, "[item]", sword());

        assertThat(platform.broadcastTexts().get(0)).as("no map button without an ImageMaps")
            .isEqualTo("[Discord] Alex: look [cat.png]");
        OutgoingMessage sent = botMessage();
        assertThat(sent.content()).as("the name is still shared").isEqualTo("**Steve** » [Diamond Sword]");
        assertThat(sent.attachments()).as("but nothing can be drawn").isEmpty();
    }
}
