package io.github.robothanzo.discordsync.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An immutable, fully validated snapshot of the configuration. Every option always has a value (its default
 * when the file does not set it). Environment overrides (such as {@code DISCORDSYNC_TOKEN}) win over file
 * values for reads but are never written back to disk.
 */
public final class DiscordSyncConfig {

    private final Map<String, Object> fileValues;
    private final Map<String, Object> overrides;

    private DiscordSyncConfig(Map<String, Object> fileValues, Map<String, Object> overrides) {
        this.fileValues = fileValues;
        this.overrides = overrides;
    }

    /** A config where every option has its default value. */
    public static DiscordSyncConfig defaults() {
        Map<String, Object> values = new HashMap<String, Object>();
        for (ConfigOption<?> option : Options.all()) {
            values.put(option.path(), option.defaultValue());
        }
        return new DiscordSyncConfig(values, Collections.<String, Object>emptyMap());
    }

    /** The effective value (environment override first, then the file value). */
    @SuppressWarnings("unchecked")
    public <T> T get(ConfigOption<T> option) {
        Object override = overrides.get(option.path());
        if (override != null) {
            return (T) override;
        }
        return (T) fileValues.get(option.path());
    }

    /** The value as stored in the file, ignoring environment overrides. */
    @SuppressWarnings("unchecked")
    public <T> T fileValue(ConfigOption<T> option) {
        return (T) fileValues.get(option.path());
    }

    public boolean isOverridden(ConfigOption<?> option) {
        return overrides.containsKey(option.path());
    }

    /** A copy with one file value replaced. */
    public <T> DiscordSyncConfig with(ConfigOption<T> option, T value) {
        Map<String, Object> copy = new HashMap<String, Object>(fileValues);
        copy.put(option.path(), value);
        return new DiscordSyncConfig(copy, overrides);
    }

    /** A copy with the given environment overrides applied. */
    DiscordSyncConfig withOverrides(Map<String, Object> newOverrides) {
        return new DiscordSyncConfig(fileValues, new HashMap<String, Object>(newOverrides));
    }

    /** Package-private factory used by the file reader. */
    static DiscordSyncConfig ofValues(Map<String, Object> values) {
        return new DiscordSyncConfig(new HashMap<String, Object>(values), Collections.<String, Object>emptyMap());
    }

    /** The options whose effective values differ from {@code other}. */
    public Set<ConfigOption<?>> changedFrom(DiscordSyncConfig other) {
        Set<ConfigOption<?>> changed = new LinkedHashSet<ConfigOption<?>>();
        for (ConfigOption<?> option : Options.all()) {
            Object mine = get(option);
            Object theirs = other.get(option);
            if (mine == null ? theirs != null : !mine.equals(theirs)) {
                changed.add(option);
            }
        }
        return changed;
    }

    /** Convenience: the event message template for an event type. */
    public String eventMessage(EventType type) {
        return get(Options.eventMessage(type));
    }

    public boolean eventEnabled(EventType type) {
        return get(Options.eventEnabled(type));
    }

    /** Values as an ordered list, for tests and diagnostics. */
    List<String> describe() {
        List<String> lines = new ArrayList<String>();
        for (ConfigOption<?> option : Options.all()) {
            lines.add(option.path() + "=" + option.display(get(option)));
        }
        return lines;
    }
}
