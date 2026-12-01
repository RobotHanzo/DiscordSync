package io.github.robothanzo.discordsync.core.config;

import java.util.List;
import java.util.Objects;

/**
 * One configuration setting: its YAML path, type, default and documentation. The config file writer, the
 * validator and the in-game config menu are all generated from these descriptors, so they cannot drift apart.
 */
public final class ConfigOption<T> {

    /** Converts between YAML / user text and a typed value. */
    public interface Codec<T> {
        /** Converts a raw value parsed from YAML. */
        T fromYaml(Object raw) throws ConfigException;

        /** Converts text typed by a user (menu click or {@code /discord config set}). */
        T parse(String input) throws ConfigException;

        /** Renders the value as a YAML scalar or flow sequence. */
        String toYaml(T value);

        /** Short human readable form of the value for menus. */
        String display(T value);

        /** Clickable choices for the menu (booleans, enums); empty when free text is expected. */
        List<String> suggestions();

        /** Describes the accepted input, e.g. {@code "whole number 0-4"}. */
        String typeName();
    }

    private final String path;
    private final Codec<T> codec;
    private final T defaultValue;
    private final String description;
    private boolean secret;
    private boolean reconnect;

    private ConfigOption(String path, Codec<T> codec, T defaultValue, String description) {
        this.path = path;
        this.codec = codec;
        this.defaultValue = defaultValue;
        this.description = description;
    }

    public static <T> ConfigOption<T> of(String path, Codec<T> codec, T defaultValue, String description) {
        return new ConfigOption<T>(path, codec, defaultValue, description);
    }

    /** Marks the value as sensitive: it is masked in menus and logs. */
    public ConfigOption<T> secret() {
        this.secret = true;
        return this;
    }

    /** Marks the setting as one that needs the Discord connection to be re-established when changed. */
    public ConfigOption<T> reconnect() {
        this.reconnect = true;
        return this;
    }

    public String path() {
        return path;
    }

    /** The top level section, i.e. the first path segment. */
    public String section() {
        int dot = path.indexOf('.');
        return dot < 0 ? path : path.substring(0, dot);
    }

    /** The last path segment. */
    public String key() {
        return path.substring(path.lastIndexOf('.') + 1);
    }

    public Codec<T> codec() {
        return codec;
    }

    public T defaultValue() {
        return defaultValue;
    }

    public String description() {
        return description;
    }

    public boolean isSecret() {
        return secret;
    }

    public boolean requiresReconnect() {
        return reconnect;
    }

    /** Menu-safe representation: secrets are masked. */
    public String display(Object value) {
        if (value == null) {
            return "";
        }
        @SuppressWarnings("unchecked")
        T typed = (T) value;
        String shown = codec.display(typed);
        if (secret) {
            return shown.isEmpty() ? "(not set)" : "•••••• (" + shown.length() + " chars)";
        }
        return shown.isEmpty() ? "(empty)" : shown;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ConfigOption && ((ConfigOption<?>) o).path.equals(path);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path);
    }

    @Override
    public String toString() {
        return path;
    }
}
