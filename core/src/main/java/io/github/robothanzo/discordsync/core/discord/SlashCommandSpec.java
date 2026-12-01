package io.github.robothanzo.discordsync.core.discord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Describes one Discord application (slash) command to register. */
public final class SlashCommandSpec {

    /** The kinds of option DiscordSync's commands use. */
    public enum OptionType { STRING, USER }

    /** One option of a slash command. */
    public static final class Option {
        private final String name;
        private final String description;
        private final OptionType type;
        private final boolean required;

        public Option(String name, String description, OptionType type, boolean required) {
            this.name = name;
            this.description = description;
            this.type = type;
            this.required = required;
        }

        public String name() {
            return name;
        }

        public String description() {
            return description;
        }

        public OptionType type() {
            return type;
        }

        public boolean isRequired() {
            return required;
        }
    }

    private final String name;
    private final String description;
    private final List<Option> options = new ArrayList<Option>();

    public SlashCommandSpec(String name, String description) {
        this.name = name;
        this.description = description;
    }

    public SlashCommandSpec option(String optionName, String optionDescription, OptionType type, boolean required) {
        options.add(new Option(optionName, optionDescription, type, required));
        return this;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public List<Option> options() {
        return Collections.unmodifiableList(options);
    }
}
