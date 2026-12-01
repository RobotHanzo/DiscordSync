package dev.robothanzo.discordsync.forge.v1_7_10.platform;

import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Routes the core's log output into the server log through Forge's log4j. */
public final class Log4jPlatformLogger implements PlatformLogger {

    private final Logger logger = LogManager.getLogger("DiscordSync");

    @Override
    public void info(String message) {
        logger.info(message);
    }

    @Override
    public void warn(String message) {
        logger.warn(message);
    }

    @Override
    public void error(String message, Throwable error) {
        if (error == null) {
            logger.error(message);
        } else {
            logger.error(message, error);
        }
    }

    @Override
    public void debug(String message) {
        // Forge's log4j filters DEBUG out of the console by default; promote to INFO when debugging is on.
        logger.info("[debug] " + message);
    }
}
