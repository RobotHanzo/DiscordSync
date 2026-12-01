package io.github.robothanzo.discordsync.core.platform;

/** Minimal logging facade so the core never depends on a specific logging framework. */
public interface PlatformLogger {

    void info(String message);

    void warn(String message);

    void error(String message, Throwable error);

    void debug(String message);

    default void error(String message) {
        error(message, null);
    }

    /** A logger that discards everything. */
    PlatformLogger NOOP = new PlatformLogger() {
        @Override
        public void info(String message) {
        }

        @Override
        public void warn(String message) {
        }

        @Override
        public void error(String message, Throwable error) {
        }

        @Override
        public void debug(String message) {
        }
    };
}
