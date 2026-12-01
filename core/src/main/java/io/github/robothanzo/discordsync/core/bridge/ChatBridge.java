package io.github.robothanzo.discordsync.core.bridge;

import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.discord.DiscordMessage;
import io.github.robothanzo.discordsync.core.discord.OutgoingMessage;
import io.github.robothanzo.discordsync.core.discord.WebhookClient;
import io.github.robothanzo.discordsync.core.link.LinkStore;
import io.github.robothanzo.discordsync.core.link.LinkedAccount;
import io.github.robothanzo.discordsync.core.platform.Platform;
import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McColor;
import io.github.robothanzo.discordsync.core.text.McText;
import io.github.robothanzo.discordsync.core.text.Templates;
import io.github.robothanzo.discordsync.core.text.TextUtil;
import io.github.robothanzo.discordsync.core.util.AvatarUrls;

import java.util.HashMap;
import java.util.LinkedHashSet;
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
    private static final long WARN_INTERVAL_MILLIS = 60_000;

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final DiscordGateway gateway;
    private final WebhookClient webhooks;
    private final LinkStore links;
    private final AtomicLong lastWarn = new AtomicLong();

    private volatile String webhookUrl = "";

    public ChatBridge(Platform platform, Supplier<DiscordSyncConfig> config, DiscordGateway gateway,
                      WebhookClient webhooks, LinkStore links) {
        this.platform = platform;
        this.config = config;
        this.gateway = gateway;
        this.webhooks = webhooks;
        this.links = links;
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
        final DiscordSyncConfig cfg = config.get();
        String channel = cfg.get(Options.CHAT_CHANNEL);
        if (!cfg.get(Options.MC_TO_DISCORD) || channel.isEmpty() || !gateway.isConnected()) {
            return;
        }
        String text = TextUtil.stripFormatting(rawMessage).trim();
        if (text.isEmpty()) {
            return;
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
            webhooks.send(url, new WebhookClient.Message(username, avatar, text, mentions))
                .whenComplete((ok, error) -> {
                    if (error != null) {
                        warnThrottled("Webhook delivery failed (" + rootMessage(error) + "); sending as the bot.");
                        gateway.sendMessage(finalChannel, OutgoingMessage.text(botText, botMentions));
                    }
                });
            return;
        }
        gateway.sendMessage(channel, OutgoingMessage.text(botFormat(cfg, player.name(), text), mentions))
            .whenComplete((ok, error) -> {
                if (error != null) {
                    warnThrottled("Could not send chat to Discord: " + rootMessage(error));
                }
            });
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
        if (cfg.get(Options.SHOW_REPLIES) && message.replyToName() != null) {
            content = "(↪ " + TextUtil.toChatLine(message.replyToName(), 32) + ") " + content;
        }
        if (content.trim().isEmpty() && message.attachments().isEmpty()) {
            return;
        }

        Map<String, String> values = new HashMap<String, String>();
        values.put("author", TextUtil.toChatLine(message.authorName(), 32));
        values.put("username", TextUtil.toChatLine(message.authorUsername(), 32));
        values.put("message", content);
        Optional<LinkedAccount> linked = links.byDiscordId(message.authorId());
        values.put("minecraft-name", linked.isPresent() ? linked.get().name() : "");

        McText text = Templates.render(cfg.get(Options.DISCORD_FORMAT), values);
        if (cfg.get(Options.SHOW_ATTACHMENTS)) {
            for (DiscordMessage.Attachment attachment : message.attachments()) {
                if (!attachment.url().startsWith("https://")) {
                    continue;
                }
                String name = TextUtil.toChatLine(attachment.name(), 40);
                text.append(McText.of(" [" + name + "]").color(McColor.AQUA).underlined()
                    .onClickOpenUrl(attachment.url()).onHover("&7Open attachment\n&8" + attachment.url()));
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
