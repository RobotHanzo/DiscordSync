package io.github.robothanzo.discordsync.core.logging;

import io.github.robothanzo.discordsync.core.platform.PlatformLogger;

/**
 * Where log output from libraries (JDA, okhttp, ...) ends up. They log through SLF4J, which needs a provider on
 * the classpath; ours forwards everything to the platform's own logger so it shows up in the server log.
 */
public final class CoreLogging {

    private static volatile PlatformLogger target = PlatformLogger.NOOP;
    private static volatile boolean debug;

    private CoreLogging() {
    }

    public static void install(PlatformLogger logger, boolean debugEnabled) {
        target = logger;
        debug = debugEnabled;
    }

    public static void setDebug(boolean debugEnabled) {
        debug = debugEnabled;
    }

    static PlatformLogger target() {
        return target;
    }

    static boolean isDebug() {
        return debug;
    }
}
