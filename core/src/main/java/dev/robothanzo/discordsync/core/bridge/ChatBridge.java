package dev.robothanzo.discordsync.core.bridge;

import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.DiscordMessage;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.discord.WebhookClient;
import dev.robothanzo.discordsync.core.image.ImageMaps;
import dev.robothanzo.discordsync.core.item.ItemImages;
import dev.robothanzo.discordsync.core.item.ItemSnapshot;
import dev.robothanzo.discordsync.core.item.ItemToken;
import dev.robothanzo.discordsync.core.link.LinkStore;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.platform.ItemSupport;
import dev.robothanzo.discordsync.core.platform.Platform;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import dev.robothanzo.discordsync.core.text.Templates;
import dev.robothanzo.discordsync.core.text.TextUtil;
import dev.robothanzo.discordsync.core.util.AvatarUrls;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The two-way chat bridge between the game and one Discord channel. */
public final class ChatBridge {

    /** Only real discord.com webhook URLs are accepted, so a typo can never send chat to some other site. */
    private static final Pattern WEBHOOK_URL =
        Pattern.compile("^https://(?:(?:canary|ptb)\\.)?discord(?:app)?\\.com/api(?:/v\\d+)?/webhooks/\\d+/[\\w-]+$");
    /** Minecraft names are 3-16 word characters. */
    private static final Pattern MENTION = Pattern.compile("(?<![\\w<])@(\\w{3,16})");
    private static final int MAX_MENTIONS = 5;
    /** A sticker, poll or embed is shown as one short grey note after the message, never a wall of text. */
    private static final int EXTRA_MAX_LENGTH = 200;
    private static final long WARN_INTERVAL_MILLIS = 60_000;

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final DiscordGateway gateway;
    private final WebhookClient webhooks;
    private final LinkStore links;
    private final ImageMaps imageMaps;
    private final ItemImages itemImages;
    private final AtomicLong lastWarn = new AtomicLong();

    private volatile String webhookUrl = "";

    public ChatBridge(Platform platform, Supplier<DiscordSyncConfig> config, DiscordGateway gateway,
                      WebhookClient webhooks, LinkStore links) {
        this(platform, config, gateway, webhooks, links, null, null);
    }

    /**
     * @param imageMaps  makes images posted in Discord viewable on in-game maps, or {@code null} for no [Map] buttons
     * @param itemImages draws shared items for Discord, or {@code null} to send only their names
     */
    public ChatBridge(Platform platform, Supplier<DiscordSyncConfig> config, DiscordGateway gateway,
                      WebhookClient webhooks, LinkStore links, ImageMaps imageMaps, ItemImages itemImages) {
        this.platform = platform;
        this.config = config;
        this.gateway = gateway;
        this.webhooks = webhooks;
        this.links = links;
        this.imageMaps = imageMaps;
        this.itemImages = itemImages;
    }

    // ------------------------------------------------------------------ webhook setup

    /** The webhook currently used for chat, or empty when messages go out as the bot. */
    public String webhookUrl() {
        return webhookUrl;
    }

    /** Works out which webhook to use: the configured one, or one found/created in the chat channel. */
    public CompletableFuture<Void> refreshWebhook() {
        final DiscordSyncConfig cfg = config.get();
        webhookUrl = "";
        if (!cfg.get(Options.WEBHOOK_ENABLED)) {
            return CompletableFuture.completedFuture(null);
        }
        String configured = cfg.get(Options.WEBHOOK_URL).trim();
        if (!configured.isEmpty()) {
            if (WEBHOOK_URL.matcher(configured).matches()) {
                webhookUrl = configured;
            } else {
                platform.logger().warn("webhook.url is not a valid Discord webhook URL; chat is sent as the bot instead.");
            }
            return CompletableFuture.completedFuture(null);
        }
        String channel = cfg.get(Options.CHAT_CHANNEL);
        if (!cfg.get(Options.WEBHOOK_AUTO_CREATE) || channel.isEmpty() || !gateway.isConnected()) {
            return CompletableFuture.completedFuture(null);
        }
        return gateway.resolveWebhook(channel, cfg.get(Options.WEBHOOK_NAME), true)
            .handle((url, error) -> {
                if (error != null) {
                    platform.logger().warn("Could not find or create a webhook in the chat channel ("
                        + rootMessage(error) + "). Grant the bot the Manage Webhooks permission, or set webhook.url. "
                        + "Chat is sent as the bot meanwhile.");
                } else if (url.isPresent()) {
                    webhookUrl = url.get();
                    platform.logger().info("Using webhook \"" + cfg.get(Options.WEBHOOK_NAME) + "\" for player chat.");
                }
                return null;
            });
    }

    // ------------------------------------------------------------------ Minecraft -> Discord

    /** Relays a chat line typed in game. */
    public void onMinecraftChat(PlatformPlayer player, String rawMessage) {
        onMinecraftChat(player, rawMessage, null);
    }

    /**
     * Relays a chat line typed in game.
     *
     * @param item what the player held when they sent it, or {@code null}. It is only used when the line contains the
     *             item token: the token becomes the item's name and pictures of the item are attached.
     */
    public void onMinecraftChat(PlatformPlayer player, String rawMessage, ItemSnapshot item) {
        final DiscordSyncConfig cfg = config.get();
        String channel = cfg.get(Options.CHAT_CHANNEL);
        if (!cfg.get(Options.MC_TO_DISCORD) || channel.isEmpty() || !gateway.isConnected()) {
            return;
        }
        String text = TextUtil.stripFormatting(rawMessage).trim();
        if (text.isEmpty()) {
            return;
        }
        CompletableFuture<List<OutgoingMessage.Attachment>> pictures = null;
        String token = cfg.get(Options.ITEMS_TOKEN);
        if (item != null && cfg.get(Options.ITEMS_ENABLED) && ItemToken.contains(text, token)) {
            text = ItemToken.replace(text, token, label(item));
            Optional<ItemSupport> support = platform.itemSupport();
            if (itemImages != null && support.isPresent()) {
                pictures = itemImages.render(support.get(), item);
            }
        }
        if (cfg.get(Options.ESCAPE_MARKDOWN)) {
            text = TextUtil.escapeMarkdown(text);
        }
        Set<String> mentions = new LinkedHashSet<String>();
        if (cfg.get(Options.RESOLVE_MENTIONS)) {
            text = resolveMentions(text, mentions);
        }

        String url = cfg.get(Options.WEBHOOK_ENABLED) ? webhookUrl : "";
        if (!url.isEmpty()) {
            Map<String, String> values = new HashMap<String, String>();
            values.put("player", player.name());
            String username = Templates.apply(cfg.get(Options.WEBHOOK_USERNAME), values);
            String avatar = AvatarUrls.resolve(cfg.get(Options.WEBHOOK_AVATAR), player.uuid(), player.name());
            final String botText = botFormat(cfg, player.name(), text);
            final Set<String> botMentions = mentions;
            final String finalChannel = channel;
            final CompletableFuture<List<OutgoingMessage.Attachment>> finalPictures = pictures;
            webhooks.send(url, new WebhookClient.Message(username, avatar, text, mentions, pictures))
                .whenComplete((ok, error) -> {
                    if (error != null) {
                        warnThrottled("Webhook delivery failed (" + rootMessage(error) + "); sending as the bot.");
                        gateway.sendMessage(finalChannel,
                            OutgoingMessage.text(botText, botMentions, picturesNow(finalPictures)));
                    }
                });
            return;
        }
        final String botText = botFormat(cfg, player.name(), text);
        final Set<String> botMentions = mentions;
        final String botChannel = channel;
        if (pictures == null) {
            sendAsBot(botChannel, OutgoingMessage.text(botText, botMentions));
        } else {
            // The text goes out as soon as the pictures are ready (a few milliseconds when they can be made at all).
            pictures.whenComplete((files, error) -> sendAsBot(botChannel,
                OutgoingMessage.text(botText, botMentions, error == null ? files
                    : Collections.<OutgoingMessage.Attachment>emptyList())));
        }
    }

    private void sendAsBot(String channel, OutgoingMessage message) {
        gateway.sendMessage(channel, message).whenComplete((ok, error) -> {
            if (error != null) {
                warnThrottled("Could not send chat to Discord: " + rootMessage(error));
            }
        });
    }

    /** The pictures of a finished render, or none when they failed. */
    private static List<OutgoingMessage.Attachment> picturesNow(
        CompletableFuture<List<OutgoingMessage.Attachment>> future) {
        if (future == null) {
            return Collections.<OutgoingMessage.Attachment>emptyList();
        }
        List<OutgoingMessage.Attachment> files = future.getNow(null);
        return files == null ? Collections.<OutgoingMessage.Attachment>emptyList() : files;
    }

    /** {@code [Diamond Sword]} or {@code [Cobblestone x64]}: how a shared item reads in text. */
    static String label(ItemSnapshot item) {
        String name = TextUtil.stripFormatting(item.name()).trim();
        return "[" + (name.isEmpty() ? item.id() : name) + (item.count() > 1 ? " x" + item.count() : "") + "]";
    }

    private String botFormat(DiscordSyncConfig cfg, String player, String message) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", player);
        values.put("message", message);
        return Templates.apply(cfg.get(Options.MC_FORMAT), values);
    }

    /** Turns {@code @Name} into a real mention when Name is a linked player (never for roles or @everyone). */
    private String resolveMentions(String text, Set<String> mentions) {
        Matcher m = MENTION.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            Optional<LinkedAccount> account = mentions.size() < MAX_MENTIONS
                ? links.byName(m.group(1)) : Optional.<LinkedAccount>empty();
            if (account.isPresent()) {
                mentions.add(account.get().discordId());
                m.appendReplacement(out, Matcher.quoteReplacement("<@" + account.get().discordId() + ">"));
            } else {
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            }
        }
        m.appendTail(out);
        return out.toString();
    }

    // ------------------------------------------------------------------ Discord -> Minecraft

    /** Relays a message written in the Discord chat channel into the game. */
    public void onDiscordMessage(DiscordMessage message) {
        DiscordSyncConfig cfg = config.get();
        if (!cfg.get(Options.DISCORD_TO_MC)
            || !message.channelId().equals(cfg.get(Options.CHAT_CHANNEL))
            || message.isSelf() || message.isWebhook()
            || (message.isBot() && cfg.get(Options.IGNORE_BOTS))) {
            return;
        }
        int max = cfg.get(Options.MAX_LENGTH);
        String content = TextUtil.toChatLine(message.content(), max);
        List<String> extras = new ArrayList<String>();
        for (String extra : message.extras()) {
            String line = TextUtil.toChatLine(extra, EXTRA_MAX_LENGTH);
            if (!line.isEmpty()) {
                extras.add(line);
            }
        }
        if (content.isEmpty() && extras.isEmpty() && message.attachments().isEmpty()) {
            return;
        }
        if (message.isForwarded()) {
            content = content.isEmpty() ? "(Forwarded)" : "(Forwarded) " + content;
        } else if (cfg.get(Options.SHOW_REPLIES) && message.replyToName() != null) {
            content = "(↪ " + TextUtil.toChatLine(message.replyToName(), 32) + ") " + content;
        }

        Map<String, String> values = new HashMap<String, String>();
        values.put("author", TextUtil.toChatLine(message.authorName(), 32));
        values.put("username", TextUtil.toChatLine(message.authorUsername(), 32));
        values.put("message", content);
        Optional<LinkedAccount> linked = links.byDiscordId(message.authorId());
        values.put("minecraft-name", linked.isPresent() ? linked.get().name() : "");

        McText text = Templates.render(cfg.get(Options.DISCORD_FORMAT), values);
        boolean first = content.isEmpty();
        for (String extra : extras) {
            text.append(McText.of(first ? extra : " " + extra).color(McColor.GRAY).italic());
            first = false;
        }
        if (cfg.get(Options.SHOW_ATTACHMENTS)) {
            for (DiscordMessage.Attachment attachment : message.attachments()) {
                if (!attachment.url().startsWith("https://")) {
                    continue;
                }
                String name = TextUtil.toChatLine(attachment.name(), 40);
                text.append(McText.of(" [" + name + "]").color(McColor.AQUA).underlined()
                    .onClickOpenUrl(attachment.url()).onHover("&7Open attachment\n&8" + attachment.url()));
                if (attachment.isMapImage() && imageMaps != null
                    && imageMaps.isOffered(attachment.url(), attachment.size())) {
                    String id = imageMaps.register(attachment.name(), attachment.url(), attachment.size(),
                        message.authorName());
                    text.append(McText.of(" [Map]").color(McColor.GREEN)
                        .onClickRun("/discord map " + id)
                        .onHover("&7Click to look at this image on a map\n&8Shown in your hand; change slot to put your item back"));
                }
            }
        }
        platform.broadcast(text);
    }

    // ------------------------------------------------------------------ helpers

    private void warnThrottled(String message) {
        long now = System.currentTimeMillis();
        long last = lastWarn.get();
        if (now - last > WARN_INTERVAL_MILLIS && lastWarn.compareAndSet(last, now)) {
            platform.logger().warn(message);
        }
    }

    static String rootMessage(Throwable error) {
        Throwable t = error;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
