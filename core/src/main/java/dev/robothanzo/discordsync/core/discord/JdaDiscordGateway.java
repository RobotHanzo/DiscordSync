package dev.robothanzo.discordsync.core.discord;

import dev.robothanzo.discordsync.core.config.ActivityKind;
import dev.robothanzo.discordsync.core.config.PresenceStatus;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import net.dv8tion.jda.api.entities.channel.middleman.StandardGuildMessageChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.session.SessionDisconnectEvent;
import net.dv8tion.jda.api.events.session.ShutdownEvent;
import net.dv8tion.jda.api.exceptions.InvalidTokenException;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.requests.CloseCode;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.FileUpload;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** {@link DiscordGateway} backed by JDA. */
public final class JdaDiscordGateway implements DiscordGateway {

    private static final int MAX_CONTENT = 2000;
    private static final long READY_TIMEOUT_SECONDS = 60;

    private final PlatformLogger logger;
    private volatile JDA jda;
    private volatile CloseCode lastCloseCode;

    public JdaDiscordGateway(PlatformLogger logger) {
        this.logger = logger;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void connect(String token, String guildId, boolean wantMessageContent, Listener listener)
        throws DiscordException {
        shutdown(2000);
        lastCloseCode = null;

        Set<GatewayIntent> intents = EnumSet.of(GatewayIntent.GUILD_MESSAGES);
        if (wantMessageContent) {
            intents.add(GatewayIntent.MESSAGE_CONTENT);
        }

        final JDA built;
        try {
            built = JDABuilder.createLight(token, intents)
                .setMemberCachePolicy(MemberCachePolicy.NONE)
                .addEventListeners(new Adapter(listener))
                .build();
        } catch (InvalidTokenException e) {
            throw DiscordException.fatal("The Discord bot token is invalid. Check discord.token in the config.", e);
        } catch (RuntimeException e) {
            throw new DiscordException("Could not start the Discord connection: " + e.getMessage(), e);
        }
        jda = built;

        ExecutorService waiter = Executors.newSingleThreadExecutor(new DaemonFactory("DiscordSync-Ready"));
        try {
            Future<JDA> ready = waiter.submit(new java.util.concurrent.Callable<JDA>() {
                @Override
                public JDA call() throws Exception {
                    return built.awaitReady();
                }
            });
            ready.get(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            built.shutdownNow();
            jda = null;
            throw new DiscordException("Timed out waiting for Discord to become ready ("
                + READY_TIMEOUT_SECONDS + "s). Check the server's internet access.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            built.shutdownNow();
            jda = null;
            throw new DiscordException("Interrupted while connecting to Discord.", e);
        } catch (ExecutionException e) {
            built.shutdownNow();
            jda = null;
            boolean fatal = lastCloseCode == CloseCode.DISALLOWED_INTENTS
                || lastCloseCode == CloseCode.AUTHENTICATION_FAILED;
            String explanation = explainFailure(e.getCause());
            throw fatal ? DiscordException.fatal(explanation, e.getCause())
                : new DiscordException(explanation, e.getCause());
        } finally {
            waiter.shutdownNow();
        }
        logger.info("Connected to Discord as " + built.getSelfUser().getName() + ".");
    }

    private String explainFailure(Throwable cause) {
        if (lastCloseCode == CloseCode.DISALLOWED_INTENTS) {
            return "Discord refused the connection because a privileged intent is disabled. Open "
                + "https://discord.com/developers/applications, select your bot, go to the Bot tab and turn on "
                + "MESSAGE CONTENT INTENT.";
        }
        if (lastCloseCode == CloseCode.AUTHENTICATION_FAILED) {
            return "The Discord bot token is invalid. Check discord.token in the config.";
        }
        String detail = cause == null ? "unknown error" : String.valueOf(cause.getMessage());
        return "Could not connect to Discord: " + detail;
    }

    @Override
    public void shutdown(long timeoutMillis) {
        JDA current = jda;
        jda = null;
        if (current == null) {
            return;
        }
        current.shutdown();
        try {
            if (!current.awaitShutdown(timeoutMillis, TimeUnit.MILLISECONDS)) {
                current.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            current.shutdownNow();
        }
    }

    @Override
    public boolean isConnected() {
        JDA current = jda;
        return current != null && current.getStatus() == JDA.Status.CONNECTED;
    }

    @Override
    public long pingMillis() {
        JDA current = jda;
        return current == null ? -1 : current.getGatewayPing();
    }

    @Override
    public String botName() {
        JDA current = jda;
        return current == null ? "" : current.getSelfUser().getName();
    }

    // ------------------------------------------------------------------ sending

    @Override
    public CompletableFuture<Void> sendMessage(String channelId, OutgoingMessage message) {
        JDA current = jda;
        if (current == null) {
            return failed(new DiscordException("Not connected to Discord."));
        }
        GuildMessageChannel channel = current.getChannelById(GuildMessageChannel.class, channelId);
        if (channel == null) {
            return failed(new DiscordException("Channel " + channelId
                + " was not found. Check the channel id and that the bot can see the channel."));
        }
        MessageCreateData data = toData(message);
        if (data == null) {
            return CompletableFuture.completedFuture(null);
        }
        return channel.sendMessage(data).submit().thenAccept(m -> { });
    }

    static MessageCreateData toData(OutgoingMessage message) {
        MessageCreateBuilder builder = new MessageCreateBuilder();
        boolean any = false;
        if (!message.content().trim().isEmpty()) {
            builder.setContent(truncate(message.content(), MAX_CONTENT));
            any = true;
        }
        if (message.embed() != null) {
            builder.setEmbeds(toEmbed(message.embed()));
            any = true;
        }
        for (OutgoingMessage.Attachment attachment : message.attachments()) {
            builder.addFiles(FileUpload.fromData(attachment.data(), attachment.name()));
            any = true;
        }
        if (!any) {
            return null;
        }
        // Nobody is ever pinged unless explicitly listed: no @everyone, @here or roles.
        builder.setAllowedMentions(Collections.<Message.MentionType>emptySet());
        if (!message.mentionUserIds().isEmpty()) {
            builder.mentionUsers(message.mentionUserIds());
        }
        return builder.build();
    }

    private static MessageEmbed toEmbed(OutgoingMessage.Embed embed) {
        EmbedBuilder builder = new EmbedBuilder();
        if (!embed.title().isEmpty()) {
            builder.setTitle(truncate(embed.title(), 256));
        }
        if (!embed.description().isEmpty()) {
            builder.setDescription(truncate(embed.description(), 4096));
        }
        builder.setColor(embed.color());
        for (String[] field : embed.fields()) {
            builder.addField(truncate(field[0], 256), truncate(field[1], 1024), "1".equals(field[2]));
        }
        if (!embed.footer().isEmpty()) {
            builder.setFooter(truncate(embed.footer(), 2048));
        }
        return builder.build();
    }

    static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    @Override
    public CompletableFuture<Optional<String>> resolveWebhook(String channelId, String name, boolean create) {
        JDA current = jda;
        if (current == null) {
            return failed(new DiscordException("Not connected to Discord."));
        }
        final StandardGuildMessageChannel channel = current.getChannelById(StandardGuildMessageChannel.class, channelId);
        if (channel == null) {
            return failed(new DiscordException("Channel " + channelId + " cannot host webhooks or was not found."));
        }
        final String wanted = name;
        final boolean mayCreate = create;
        return channel.retrieveWebhooks().submit().thenCompose(webhooks -> {
            for (Webhook webhook : webhooks) {
                if (webhook.getName().equals(wanted) && webhook.getToken() != null) {
                    return CompletableFuture.completedFuture(Optional.of(webhook.getUrl()));
                }
            }
            if (!mayCreate) {
                return CompletableFuture.completedFuture(Optional.<String>empty());
            }
            return channel.createWebhook(wanted).submit().thenApply(w -> Optional.of(w.getUrl()));
        });
    }

    // ------------------------------------------------------------------ presence & topic

    @Override
    public void setPresence(PresenceStatus status, ActivityKind kind, String text) {
        JDA current = jda;
        if (current == null) {
            return;
        }
        String shown = truncate(text, 128);
        Activity activity;
        switch (kind) {
            case WATCHING:
                activity = Activity.watching(shown);
                break;
            case LISTENING:
                activity = Activity.listening(shown);
                break;
            case COMPETING:
                activity = Activity.competing(shown);
                break;
            case CUSTOM_STATUS:
                activity = Activity.customStatus(shown);
                break;
            case PLAYING:
            default:
                activity = Activity.playing(shown);
                break;
        }
        OnlineStatus online;
        switch (status) {
            case IDLE:
                online = OnlineStatus.IDLE;
                break;
            case DO_NOT_DISTURB:
                online = OnlineStatus.DO_NOT_DISTURB;
                break;
            case INVISIBLE:
                online = OnlineStatus.INVISIBLE;
                break;
            case ONLINE:
            default:
                online = OnlineStatus.ONLINE;
                break;
        }
        current.getPresence().setPresence(online, activity);
    }

    @Override
    public CompletableFuture<Void> setChannelTopic(String channelId, String topic) {
        JDA current = jda;
        if (current == null) {
            return failed(new DiscordException("Not connected to Discord."));
        }
        StandardGuildMessageChannel channel = current.getChannelById(StandardGuildMessageChannel.class, channelId);
        if (channel == null) {
            return failed(new DiscordException("Channel " + channelId + " was not found."));
        }
        String wanted = truncate(topic, 1024);
        if (wanted.equals(channel.getTopic())) {
            return CompletableFuture.completedFuture(null);
        }
        return channel.getManager().setTopic(wanted).submit();
    }

    // ------------------------------------------------------------------ slash commands

    @Override
    public CompletableFuture<Void> registerCommands(String guildId, List<SlashCommandSpec> commands) {
        JDA current = jda;
        if (current == null) {
            return failed(new DiscordException("Not connected to Discord."));
        }
        List<SlashCommandData> data = new ArrayList<SlashCommandData>();
        for (SlashCommandSpec spec : commands) {
            SlashCommandData command = Commands.slash(spec.name(), truncate(spec.description(), 100));
            for (SlashCommandSpec.Option option : spec.options()) {
                command.addOptions(new OptionData(
                    option.type() == SlashCommandSpec.OptionType.USER ? OptionType.USER : OptionType.STRING,
                    option.name(), truncate(option.description(), 100), option.isRequired()));
            }
            data.add(command);
        }
        if (!guildId.isEmpty()) {
            Guild guild = current.getGuildById(guildId);
            if (guild == null) {
                return failed(new DiscordException("Guild " + guildId + " was not found. Check discord.guild-id and "
                    + "that the bot was invited with the applications.commands scope."));
            }
            return guild.updateCommands().addCommands(data).submit().thenAccept(c -> { });
        }
        return current.updateCommands().addCommands(data).submit().thenAccept(c -> { });
    }

    // ------------------------------------------------------------------ members & roles

    @Override
    public CompletableFuture<Set<String>> memberRoleIds(String guildId, String userId) {
        JDA current = jda;
        Guild guild = current == null ? null : current.getGuildById(guildId);
        if (guild == null) {
            return failed(new DiscordException("Guild " + guildId + " is not available."));
        }
        return guild.retrieveMemberById(userId).submit().thenApply(member -> {
            Set<String> ids = new HashSet<String>();
            for (Role role : member.getRoles()) {
                ids.add(role.getId());
            }
            return ids;
        });
    }

    @Override
    public CompletableFuture<Void> addRole(String guildId, String userId, String roleId) {
        return changeRole(guildId, userId, roleId, true);
    }

    @Override
    public CompletableFuture<Void> removeRole(String guildId, String userId, String roleId) {
        return changeRole(guildId, userId, roleId, false);
    }

    private CompletableFuture<Void> changeRole(String guildId, String userId, String roleId, boolean add) {
        JDA current = jda;
        Guild guild = current == null ? null : current.getGuildById(guildId);
        Role role = guild == null ? null : guild.getRoleById(roleId);
        if (guild == null || role == null) {
            return failed(new DiscordException("Role " + roleId + " was not found in guild " + guildId + "."));
        }
        UserSnowflake user = UserSnowflake.fromId(userId);
        return (add ? guild.addRoleToMember(user, role) : guild.removeRoleFromMember(user, role)).submit();
    }

    // ------------------------------------------------------------------ helpers

    private static <T> CompletableFuture<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<T>();
        future.completeExceptionally(error);
        return future;
    }

    private static final class DaemonFactory implements java.util.concurrent.ThreadFactory {
        private final String name;

        DaemonFactory(String name) {
            this.name = name;
        }

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        }
    }

    /** Translates JDA events into {@link Listener} callbacks. */
    private final class Adapter extends ListenerAdapter {
        private final Listener listener;

        Adapter(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void onReady(ReadyEvent event) {
            listener.onReady();
        }

        @Override
        public void onShutdown(ShutdownEvent event) {
            lastCloseCode = event.getCloseCode();
        }

        @Override
        public void onSessionDisconnect(SessionDisconnectEvent event) {
            CloseCode code = event.getCloseCode();
            if (code != null) {
                lastCloseCode = code;
            }
            listener.onDisconnected(code == null ? "connection lost" : code.getMeaning());
        }

        @Override
        public void onMessageReceived(MessageReceivedEvent event) {
            if (!event.isFromGuild()) {
                return;
            }
            Message message = event.getMessage();
            User author = message.getAuthor();
            Member member = message.getMember();

            List<DiscordMessage.Attachment> attachments = new ArrayList<DiscordMessage.Attachment>();
            for (Message.Attachment attachment : message.getAttachments()) {
                attachments.add(new DiscordMessage.Attachment(attachment.getFileName(), attachment.getUrl(),
                    attachment.getContentType(), attachment.getSize()));
            }
            String replyTo = null;
            Message referenced = message.getReferencedMessage();
            if (referenced != null) {
                Member refMember = referenced.getMember();
                replyTo = refMember != null ? refMember.getEffectiveName() : referenced.getAuthor().getEffectiveName();
            }
            JDA current = jda;
            boolean self = current != null && author.getIdLong() == current.getSelfUser().getIdLong();
            listener.onMessage(new DiscordMessage(
                message.getChannelId(),
                author.getId(),
                member != null ? member.getEffectiveName() : author.getEffectiveName(),
                author.getName(),
                author.isBot(),
                message.isWebhookMessage(),
                self,
                message.getContentDisplay(),
                attachments,
                replyTo));
        }

        @Override
        public void onSlashCommandInteraction(final SlashCommandInteractionEvent event) {
            Map<String, String> options = new HashMap<String, String>();
            for (OptionMapping option : event.getOptions()) {
                options.put(option.getName(), option.getAsString());
            }
            Set<String> roles = new HashSet<String>();
            Member member = event.getMember();
            if (member != null) {
                for (Role role : member.getRoles()) {
                    roles.add(role.getId());
                }
            }
            SlashInvocation.Responder responder = new SlashInvocation.Responder() {
                @Override
                public void defer(boolean ephemeral) {
                    if (!event.isAcknowledged()) {
                        event.deferReply(ephemeral).queue();
                    }
                }

                @Override
                public void reply(OutgoingMessage message, boolean ephemeral) {
                    MessageCreateData data = toData(message);
                    if (data == null) {
                        data = new MessageCreateBuilder().setContent("(no output)").build();
                    }
                    if (event.isAcknowledged()) {
                        event.getHook().sendMessage(data).queue();
                    } else {
                        event.reply(data).setEphemeral(ephemeral).queue();
                    }
                }
            };
            listener.onCommand(new SlashInvocation(event.getName(), options, event.getUser().getId(),
                event.getUser().getName(), roles, responder));
        }
    }
}
