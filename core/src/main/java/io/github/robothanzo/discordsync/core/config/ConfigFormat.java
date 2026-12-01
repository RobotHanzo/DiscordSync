package io.github.robothanzo.discordsync.core.config;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes the YAML config file. The file is generated from {@link Options}, comments included. */
public final class ConfigFormat {

    /** The outcome of parsing a config file. */
    public static final class ParseResult {
        private final DiscordSyncConfig config;
        private final List<String> warnings;
        private final boolean complete;

        ParseResult(DiscordSyncConfig config, List<String> warnings, boolean complete) {
            this.config = config;
            this.warnings = warnings;
            this.complete = complete;
        }

        public DiscordSyncConfig config() {
            return config;
        }

        /** Unknown keys and similar non-fatal notes. */
        public List<String> warnings() {
            return warnings;
        }

        /** False when some options were absent from the file (the file should be rewritten to add them). */
        public boolean isComplete() {
            return complete;
        }
    }

    private ConfigFormat() {
    }

    /**
     * Parses YAML text. Missing options take their defaults; every invalid value is reported together in the
     * thrown {@link ConfigException} so users can fix them all at once.
     */
    public static ParseResult parse(String yamlText) throws ConfigException {
        Object root;
        try {
            LoaderOptions loaderOptions = new LoaderOptions();
            loaderOptions.setCodePointLimit(4 * 1024 * 1024);
            root = new Yaml(new SafeConstructor(loaderOptions)).load(yamlText);
        } catch (YAMLException e) {
            throw new ConfigException("the file is not valid YAML: " + firstLine(e.getMessage()), e);
        }
        if (root != null && !(root instanceof Map)) {
            throw new ConfigException("the file must contain a YAML mapping (key: value pairs) at the top level");
        }

        Map<String, Object> flat = new LinkedHashMap<String, Object>();
        if (root != null) {
            flatten("", (Map<?, ?>) root, flat);
        }

        Map<String, Object> values = new HashMap<String, Object>();
        List<String> problems = new ArrayList<String>();
        List<String> warnings = new ArrayList<String>();
        boolean complete = true;

        for (ConfigOption<?> option : Options.all()) {
            if (!flat.containsKey(option.path())) {
                values.put(option.path(), option.defaultValue());
                complete = false;
                continue;
            }
            try {
                values.put(option.path(), option.codec().fromYaml(flat.get(option.path())));
            } catch (ConfigException e) {
                problems.add(option.path() + ": " + e.getMessage());
                values.put(option.path(), option.defaultValue());
            }
        }
        for (String path : flat.keySet()) {
            if (Options.byPath(path) == null) {
                warnings.add("unknown setting '" + path + "' (ignored)");
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigException(problems);
        }
        return new ParseResult(DiscordSyncConfig.ofValues(values), warnings, complete);
    }

    private static void flatten(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
            if (entry.getValue() instanceof Map) {
                flatten(key, (Map<?, ?>) entry.getValue(), out);
            } else {
                out.put(key, entry.getValue());
            }
        }
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "unknown error";
        }
        int nl = message.indexOf('\n');
        return nl < 0 ? message : message.substring(0, nl);
    }

    // ------------------------------------------------------------------ writing

    private static final class Node {
        final String name;
        final Map<String, Node> children = new LinkedHashMap<String, Node>();
        ConfigOption<?> option;

        Node(String name) {
            this.name = name;
        }
    }

    /** Renders the configuration as a commented YAML document. Environment overrides are not written. */
    public static String render(DiscordSyncConfig config, String version) {
        Node root = new Node("");
        for (ConfigOption<?> option : Options.all()) {
            Node node = root;
            for (String segment : option.path().split("\\.")) {
                Node child = node.children.get(segment);
                if (child == null) {
                    child = new Node(segment);
                    node.children.put(segment, child);
                }
                node = child;
            }
            node.option = option;
        }

        StringBuilder out = new StringBuilder();
        out.append("# DiscordSync ").append(version).append('\n');
        out.append("# Two-way chat sync between Minecraft and Discord.\n");
        out.append("#\n");
        out.append("# Edit this file and save: changes are applied automatically (see general.watch-config-file),\n");
        out.append("# or run /discord reload. You can also change settings in game with /discord config.\n");
        out.append("# Quick start: set discord.token and discord.chat-channel-id, then run /discord reload.\n");

        for (Node section : root.children.values()) {
            out.append('\n');
            out.append("# ==============================================================================\n");
            out.append("# ").append(Options.sectionTitle(section.name).toUpperCase(java.util.Locale.ROOT)).append('\n');
            for (String line : Options.sectionDescription(section.name).split("\n")) {
                if (!line.isEmpty()) {
                    out.append("# ").append(line).append('\n');
                }
            }
            out.append("# ==============================================================================\n");
            renderNode(out, section, config, 0);
        }
        return out.toString();
    }

    private static void renderNode(StringBuilder out, Node node, DiscordSyncConfig config, int depth) {
        String indent = repeat("  ", depth);
        out.append(indent).append(node.name).append(":\n");
        boolean first = true;
        for (Node child : node.children.values()) {
            if (child.option != null) {
                if (!first) {
                    out.append('\n');
                }
                renderLeaf(out, child, config, depth + 1);
            } else {
                out.append('\n');
                renderNode(out, child, config, depth + 1);
            }
            first = false;
        }
    }

    private static void renderLeaf(StringBuilder out, Node leaf, DiscordSyncConfig config, int depth) {
        String indent = repeat("  ", depth);
        ConfigOption<?> option = leaf.option;
        for (String line : option.description().split("\n")) {
            out.append(indent).append("# ").append(line).append('\n');
        }
        out.append(indent).append(leaf.name).append(": ").append(yamlValue(option, config)).append('\n');
    }

    private static <T> String yamlValue(ConfigOption<T> option, DiscordSyncConfig config) {
        return option.codec().toYaml(config.fileValue(option));
    }

    private static String repeat(String s, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(s);
        }
        return sb.toString();
    }
}
