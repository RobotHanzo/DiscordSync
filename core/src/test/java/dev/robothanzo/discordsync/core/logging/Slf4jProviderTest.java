package dev.robothanzo.discordsync.core.logging;

import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JDA and its dependencies log through SLF4J. Without a provider those messages vanish (and SLF4J complains),
 * so DiscordSync registers its own which forwards to the platform logger.
 */
class Slf4jProviderTest {

    private RecordingLogger log;

    @BeforeEach
    void install() {
        log = new RecordingLogger();
        CoreLogging.install(log, false);
    }

    @AfterEach
    void reset() {
        CoreLogging.install(dev.robothanzo.discordsync.core.platform.PlatformLogger.NOOP, false);
    }

    @Test
    void theProviderIsDiscoveredAutomaticallyThroughTheServiceFile() {
        Logger logger = LoggerFactory.getLogger("net.dv8tion.jda.api.JDA");

        assertThat(logger.getClass().getSimpleName()).isEqualTo("PlatformSlf4jLogger");
    }

    @Test
    void messagesReachThePlatformLoggerWithAFormattedBody() {
        Logger logger = LoggerFactory.getLogger("net.dv8tion.jda.internal.JDAImpl");

        logger.info("Login Successful as {} after {}ms", "Bot", 120);

        assertThat(log.infos).containsExactly("[JDAImpl] Login Successful as Bot after 120ms");
    }

    @Test
    void warningsAndErrorsKeepTheirSeverity() {
        Logger logger = LoggerFactory.getLogger("okhttp3.internal.Foo");

        logger.warn("slow response");
        logger.error("boom", new IllegalStateException("bad"));

        assertThat(log.warnings).hasSize(1);
        assertThat(log.errors).containsExactly("[Foo] boom");
    }

    @Test
    void aWarningWithAnExceptionMentionsIt() {
        LoggerFactory.getLogger("x.Y").warn("trouble", new RuntimeException("cause here"));

        assertThat(log.warnings.get(0)).contains("trouble").contains("cause here");
    }

    @Test
    void debugAndTraceAreSilentUnlessDebuggingIsOn() {
        Logger logger = LoggerFactory.getLogger("x.Quiet");

        logger.debug("hidden");
        logger.trace("hidden too");
        assertThat(log.debugs).isEmpty();
        assertThat(logger.isDebugEnabled()).isFalse();

        CoreLogging.setDebug(true);
        logger.debug("now visible");

        assertThat(logger.isDebugEnabled()).isTrue();
        assertThat(log.debugs).containsExactly("[Quiet] now visible");
    }

    @Test
    void theSameNameGivesTheSameLogger() {
        assertThat(LoggerFactory.getLogger("same.Name")).isSameAs(LoggerFactory.getLogger("same.Name"));
    }
}
