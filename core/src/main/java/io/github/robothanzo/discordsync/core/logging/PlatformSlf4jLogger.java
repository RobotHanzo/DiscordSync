package io.github.robothanzo.discordsync.core.logging;

import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;

/** An SLF4J logger that forwards to the {@link io.github.robothanzo.discordsync.core.platform.PlatformLogger}. */
final class PlatformSlf4jLogger extends LegacyAbstractLogger {

    private static final long serialVersionUID = 1L;

    PlatformSlf4jLogger(String name) {
        this.name = name;
    }

    @Override
    protected String getFullyQualifiedCallerName() {
        return null;
    }

    @Override
    protected void handleNormalizedLoggingCall(Level level, Marker marker, String messagePattern, Object[] arguments,
                                               Throwable throwable) {
        String message = "[" + shortName() + "] " + MessageFormatter.basicArrayFormat(messagePattern, arguments);
        switch (level) {
            case ERROR:
                CoreLogging.target().error(message, throwable);
                break;
            case WARN:
                CoreLogging.target().warn(throwable == null ? message : message + " (" + throwable + ")");
                break;
            case INFO:
                CoreLogging.target().info(message);
                break;
            default:
                if (CoreLogging.isDebug()) {
                    CoreLogging.target().debug(message);
                }
        }
    }

    private String shortName() {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(dot + 1);
    }

    @Override
    public boolean isTraceEnabled() {
        return false;
    }

    @Override
    public boolean isDebugEnabled() {
        return CoreLogging.isDebug();
    }

    @Override
    public boolean isInfoEnabled() {
        return true;
    }

    @Override
    public boolean isWarnEnabled() {
        return true;
    }

    @Override
    public boolean isErrorEnabled() {
        return true;
    }
}
