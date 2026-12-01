package io.github.robothanzo.discordsync.core.logging;

import org.slf4j.ILoggerFactory;
import org.slf4j.IMarkerFactory;
import org.slf4j.helpers.BasicMarkerFactory;
import org.slf4j.helpers.NOPMDCAdapter;
import org.slf4j.spi.MDCAdapter;
import org.slf4j.spi.SLF4JServiceProvider;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Registers DiscordSync as the SLF4J backend (via {@code META-INF/services}). Inside the shipped mod jar SLF4J
 * is relocated, so this can never collide with another mod's logging setup.
 */
public final class DsSlf4jServiceProvider implements SLF4JServiceProvider {

    private final ConcurrentMap<String, PlatformSlf4jLogger> loggers = new ConcurrentHashMap<String, PlatformSlf4jLogger>();
    private final ILoggerFactory loggerFactory = name -> {
        PlatformSlf4jLogger existing = loggers.get(name);
        if (existing != null) {
            return existing;
        }
        PlatformSlf4jLogger created = new PlatformSlf4jLogger(name);
        PlatformSlf4jLogger raced = loggers.putIfAbsent(name, created);
        return raced == null ? created : raced;
    };
    private final IMarkerFactory markerFactory = new BasicMarkerFactory();
    private final MDCAdapter mdcAdapter = new NOPMDCAdapter();

    @Override
    public ILoggerFactory getLoggerFactory() {
        return loggerFactory;
    }

    @Override
    public IMarkerFactory getMarkerFactory() {
        return markerFactory;
    }

    @Override
    public MDCAdapter getMDCAdapter() {
        return mdcAdapter;
    }

    @Override
    public String getRequestedApiVersion() {
        return "2.0.99";
    }

    @Override
    public void initialize() {
        // nothing to set up: output goes to whatever CoreLogging points at
    }
}
