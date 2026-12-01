package io.github.robothanzo.discordsync.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A configuration value or file was invalid. Carries every problem found so users can fix them in one go. */
public class ConfigException extends Exception {

    private static final long serialVersionUID = 1L;

    private final ArrayList<String> problems = new ArrayList<String>();

    public ConfigException(String message) {
        super(message);
        problems.add(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
        problems.add(message);
    }

    public ConfigException(List<String> problems) {
        super(problems.size() == 1 ? problems.get(0) : problems.size() + " configuration problems: " + problems);
        this.problems.addAll(problems);
    }

    public List<String> problems() {
        return Collections.unmodifiableList(problems);
    }
}
