package dev.robothanzo.discordsync.core.bridge;

import dev.robothanzo.discordsync.core.config.EventStyle;
import dev.robothanzo.discordsync.core.config.EventType;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.discord.DiscordGateway;
import dev.robothanzo.discordsync.core.discord.OutgoingMessage;
import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import dev.robothanzo.discordsync.core.testsupport.TestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EventAnnouncerTest {

    private static final String CHAT = "555555555555555555";
    private static final String EVENTS = "666666666666666666";

    private TestConfig config;
    private DiscordGateway gateway;
    private RecordingLogger log;
    private EventAnnouncer announcer;

    @BeforeEach
    void setUp() {
        config = new TestConfig();
        config.set(Options.CHAT_CHANNEL, CHAT);
        gateway = mock(DiscordGateway.class);
        when(gateway.isConnected()).thenReturn(true);
        when(gateway.sendMessage(anyString(), any(OutgoingMessage.class)))
            .thenReturn(CompletableFuture.<Void>completedFuture(null));
        log = new RecordingLogger();
        announcer = new EventAnnouncer(config, gateway, log);
    }

    private OutgoingMessage sent(String channel) {
        ArgumentCaptor<OutgoingMessage> captor = ArgumentCaptor.forClass(OutgoingMessage.class);
        verify(gateway).sendMessage(eq(channel), captor.capture());
        return captor.getValue();
    }

    private static Map<String, String> values(String... kv) {
        Map<String, String> map = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }

    @Test
    void announcesWithTheConfiguredTemplate() {
        announcer.announcePlayer(EventType.JOIN, "Steve");

        assertThat(sent(CHAT).content()).isEqualTo(":inbox_tray: **Steve** joined the server");
    }

    @Test
    void everyEventHasAWorkingDefaultTemplate() {
        Map<String, String> all = values("player", "Steve", "message", "Steve fell", "advancement", "Taking Inventory",
            "description", "Press E", "seconds", "42", "reason", "Timed out", "exception", "NPE", "report", "c.txt",
            "description", "desc");
        for (EventType type : EventType.values()) {
            String text = dev.robothanzo.discordsync.core.text.Templates.apply(type.defaultMessage(), all);

            assertThat(text).as(type.name()).doesNotContain("{").doesNotContain("}");
        }
    }

    @Test
    void deathAdvancementAndServerEventsFillTheirPlaceholders() {
        announcer.announce(EventType.DEATH, values("player", "Steve", "message", "Steve was slain by Zombie"));
        announcer.announce(EventType.ADVANCEMENT, values("player", "Alex", "advancement", "Taking Inventory",
            "description", "Press 'E'"));
        announcer.announce(EventType.SERVER_START, values("seconds", "17"));

        ArgumentCaptor<OutgoingMessage> captor = ArgumentCaptor.forClass(OutgoingMessage.class);
        verify(gateway, org.mockito.Mockito.times(3)).sendMessage(eq(CHAT), captor.capture());
        assertThat(captor.getAllValues().get(0).content()).isEqualTo(":skull: Steve was slain by Zombie");
        assertThat(captor.getAllValues().get(1).content())
            .isEqualTo(":trophy: **Alex** has made the advancement **Taking Inventory**");
        assertThat(captor.getAllValues().get(2).content()).isEqualTo(":white_check_mark: **Server started** in 17s");
    }

    @Test
    void disabledEventsAreNotAnnounced() {
        config.set(Options.eventEnabled(EventType.JOIN), false);

        announcer.announcePlayer(EventType.JOIN, "Steve");

        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
    }

    @Test
    void anEmptyTemplateSilencesAnEvent() {
        config.set(Options.eventMessage(EventType.LEAVE), "   ");

        announcer.announcePlayer(EventType.LEAVE, "Steve");

        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
    }

    @Test
    void usesTheEventsChannelWhenConfiguredElseTheChatChannel() {
        config.set(Options.EVENTS_CHANNEL, EVENTS);

        announcer.announcePlayer(EventType.JOIN, "Steve");

        sent(EVENTS);
        verify(gateway, never()).sendMessage(eq(CHAT), any(OutgoingMessage.class));
    }

    @Test
    void nothingHappensWithoutAnyChannelOrConnection() {
        config.set(Options.CHAT_CHANNEL, "");
        announcer.announcePlayer(EventType.JOIN, "Steve");
        config.set(Options.CHAT_CHANNEL, CHAT);
        when(gateway.isConnected()).thenReturn(false);
        announcer.announcePlayer(EventType.JOIN, "Steve");

        verify(gateway, never()).sendMessage(anyString(), any(OutgoingMessage.class));
    }

    @Test
    void embedStyleSendsAColoredEmbedInsteadOfText() {
        config.set(Options.EVENT_STYLE, EventStyle.EMBED);

        announcer.announcePlayer(EventType.JOIN, "Steve");

        OutgoingMessage message = sent(CHAT);
        assertThat(message.content()).isEmpty();
        assertThat(message.embed().description()).isEqualTo(":inbox_tray: **Steve** joined the server");
        assertThat(message.embed().color()).isEqualTo(EventType.JOIN.color());
    }

    @Test
    void minecraftFormattingCodesInValuesAreStripped() {
        announcer.announce(EventType.DEATH, values("player", "Steve", "message", "§cSteve§r was slain"));

        assertThat(sent(CHAT).content()).isEqualTo(":skull: Steve was slain");
    }

    @Test
    void aCodeBlockIsAppendedAndCannotBreakOutOfIt() {
        announcer.announce(EventType.HANG, values("seconds", "60"), "at Foo.bar(Foo.java:1)\n```evil");

        String content = sent(CHAT).content();
        assertThat(content).startsWith(":warning: **Server is not responding** (no tick for 60s)\n```\n")
            .contains("at Foo.bar(Foo.java:1)").endsWith("\n```");
        assertThat(content.indexOf("```evil")).as("a stray fence inside the trace is neutralised").isEqualTo(-1);
        assertThat(content.length()).isLessThanOrEqualTo(2000);
    }

    @Test
    void aHugeStackTraceIsTruncatedToFitDiscordsLimit() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            sb.append("at some.very.long.ClassName.method").append(i).append("(File.java:1)\n");
        }

        announcer.announce(EventType.HANG, values("seconds", "60"), sb.toString());

        assertThat(sent(CHAT).content().length()).isLessThanOrEqualTo(2000);
    }

    @Test
    void aFailureIsLoggedAndTheFutureStillCompletesExceptionally() {
        CompletableFuture<Void> failed = new CompletableFuture<Void>();
        failed.completeExceptionally(new RuntimeException("Missing Access"));
        when(gateway.sendMessage(anyString(), any(OutgoingMessage.class))).thenReturn(failed);

        CompletableFuture<Void> result = announcer.announcePlayer(EventType.JOIN, "Steve");

        assertThat(result.isCompletedExceptionally()).isTrue();
        assertThat(log.warnings).anyMatch(w -> w.contains("join") && w.contains("Missing Access"));
    }
}
