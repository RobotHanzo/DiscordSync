package io.github.robothanzo.discordsync.core.testsupport;

import io.github.robothanzo.discordsync.core.platform.PlatformLogger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps every log line so tests can assert on them. */
public final class RecordingLogger implements PlatformLogger {

    public final List<String> infos = new CopyOnWriteArrayList<String>();
    public final List<String> warnings = new CopyOnWriteArrayList<String>();
    public final List<String> errors = new CopyOnWriteArrayList<String>();
    public final List<String> debugs = new CopyOnWriteArrayList<String>();

    @Override
    public void info(String message) {
        infos.add(message);
    }

    @Override
    public void warn(String message) {
        warnings.add(message);
    }

    @Override
    public void error(String message, Throwable error) {
        errors.add(message);
    }

    @Override
    public void debug(String message) {
        debugs.add(message);
    }

    public boolean anyContains(String fragment) {
        for (List<String> list : java.util.Arrays.asList(infos, warnings, errors, debugs)) {
            for (String line : list) {
                if (line.contains(fragment)) {
                    return true;
                }
            }
        }
        return false;
    }
}
