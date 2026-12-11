package dev.robothanzo.discordsync.core.command;

import dev.robothanzo.discordsync.core.assets.AssetManager;
import dev.robothanzo.discordsync.core.assets.IconPackUpdate;
import dev.robothanzo.discordsync.core.config.ConfigException;
import dev.robothanzo.discordsync.core.config.ConfigManager;
import dev.robothanzo.discordsync.core.config.ConfigOption;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.platform.CommandSource;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import dev.robothanzo.discordsync.core.text.TextUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The interactive {@code /discord config} editor. Everything is rendered as clickable chat lines generated from
 * the option table: booleans and enums become one-click buttons, other values open the chat box pre-filled.
 * Every edit is validated, saved and applied immediately (no reload needed).
 */
public final class ConfigMenu {

    private static final int PAGE_SIZE = 6;
    private static final int VALUE_PREVIEW = 36;
    private static final String BASE = "/discord config";

    private final ConfigManager manager;
    /** Tells which inventory icon pack is installed; {@code null} where that is not known (tests). */
    private final AssetManager assets;

    public ConfigMenu(ConfigManager manager) {
        this(manager, null);
    }

    public ConfigMenu(ConfigManager manager, AssetManager assets) {
        this.manager = manager;
        this.assets = assets;
    }

    // ------------------------------------------------------------------ entry point

    public void handle(CommandSource source, String[] args) {
        if (args.length == 0) {
            sendAll(source, mainPage());
            return;
        }
        String first = args[0].toLowerCase(Locale.ROOT);
        switch (first) {
            case "help":
                sendAll(source, helpPage());
                return;
            case "get":
                get(source, args);
                return;
            case "set":
                set(source, args);
                return;
            case "add":
            case "remove":
                editList(source, args, first.equals("add"));
                return;
            case "reset":
                reset(source, args);
                return;
            default:
                break;
        }
        if (Options.sections().contains(first)) {
            int page = 1;
            if (args.length > 1) {
                try {
                    page = Integer.parseInt(args[1]);
                } catch (NumberFormatException ignored) {
                    // keep page 1
                }
            }
            sendAll(source, sectionPage(first, page));
            return;
        }
        source.sendMessage(error("Unknown section or action '" + args[0] + "'. Use " + BASE + " to see the menu."));
    }

    // ------------------------------------------------------------------ pages

    List<McText> mainPage() {
        List<McText> lines = new ArrayList<McText>();
        DiscordSyncConfig cfg = manager.get();
        lines.add(header("DiscordSync settings"));
        lines.add(gray("Click a section to edit it. Changes are saved to " + manager.file().getFileName()
            + " and applied immediately."));

        boolean tokenSet = !cfg.get(Options.TOKEN).isEmpty();
        boolean channelSet = !cfg.get(Options.CHAT_CHANNEL).isEmpty();
        lines.add(check(tokenSet, "Bot token", "discord"));
        lines.add(check(channelSet, "Chat channel", "discord"));

        for (String section : Options.sections()) {
            McText line = McText.of(" ▸ ").color(McColor.DARK_GRAY)
                .append(McText.of(Options.sectionTitle(section)).color(McColor.YELLOW).bold())
                .append(McText.of(" - " + Options.sectionDescription(section)).color(McColor.GRAY));
            line.onClickRun(BASE + " " + section).onHover("&eOpen &f" + Options.sectionTitle(section));
            lines.add(line);
        }
        lines.add(McText.empty()
            .append(button("[Reload from disk]", McColor.AQUA, "/discord reload", "Re-read the file and reconnect"))
            .append(" ")
            .append(button("[Help]", McColor.AQUA, BASE + " help", "How to edit settings by command")));
        return lines;
    }

    private McText check(boolean ok, String what, String section) {
        McText line = McText.of(ok ? " ✔ " : " ✘ ").color(ok ? McColor.GREEN : McColor.RED)
            .append(McText.of(what + (ok ? " is set" : " is not set")).color(ok ? McColor.GRAY : McColor.RED));
        if (!ok) {
            line.onClickRun(BASE + " " + section).onHover("&eClick to set it");
        }
        return line;
    }

    List<McText> sectionPage(String section, int requestedPage) {
        List<ConfigOption<?>> options = Options.inSection(section);
        int pages = Math.max(1, (options.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(Math.max(1, requestedPage), pages);
        List<McText> lines = new ArrayList<McText>();
        lines.add(header(Options.sectionTitle(section) + (pages > 1 ? "  (page " + page + "/" + pages + ")" : "")));
        DiscordSyncConfig cfg = manager.get();
        int from = (page - 1) * PAGE_SIZE;
        for (int i = from; i < Math.min(options.size(), from + PAGE_SIZE); i++) {
            lines.add(row(options.get(i), cfg));
        }
        if ("assets".equals(section)) {
            lines.addAll(iconPackLines());
        }
        McText nav = McText.empty().append(button("[« Sections]", McColor.AQUA, BASE, "Back to the main menu"));
        if (page > 1) {
            nav.append(" ").append(button("[‹ Prev]", McColor.AQUA, BASE + " " + section + " " + (page - 1), "Previous page"));
        }
        if (page < pages) {
            nav.append(" ").append(button("[Next ›]", McColor.AQUA, BASE + " " + section + " " + (page + 1), "Next page"));
        }
        lines.add(nav);
        return lines;
    }

    /** Which inventory icon pack is installed, and the one button that installs it or brings it up to date. */
    private List<McText> iconPackLines() {
        List<McText> lines = new ArrayList<McText>();
        String command = "/discord update-icons";
        if (assets == null) {
            lines.add(button("[Update inventory icons]", McColor.AQUA, command,
                "Install the inventory icon pack, or update it to the newest revision"));
            return lines;
        }
        lines.add(McText.of(" Inventory icons: ").color(McColor.YELLOW)
            .append(McText.of(assets.inventoryIconStatus()).color(McColor.GRAY)));
        Optional<IconPackUpdate> update = assets.inventoryIconUpdate();
        if (update.isPresent()) {
            IconPackUpdate newer = update.get();
            lines.add(button("[Update inventory icons to revision " + newer.latestRevision() + "]", McColor.GOLD, command,
                newer.summary()));
        } else if (assets.hasInventoryIcons()) {
            lines.add(button("[Check for icon updates]", McColor.AQUA, command,
                "Look for a newer inventory icon pack and install it"));
        } else {
            lines.add(button("[Install inventory icons]", McColor.AQUA, command,
                "Download the inventory icon pack (the GTNH pack unless assets.inventory-icons-url says otherwise)"));
        }
        return lines;
    }

    private <T> McText row(ConfigOption<T> option, DiscordSyncConfig cfg) {
        T value = cfg.fileValue(option);
        String path = option.path();
        McText line = McText.empty().append(keyLabel(option)).append(McText.of(": ").color(McColor.DARK_GRAY));

        List<String> choices = option.codec().suggestions();
        if (!choices.isEmpty()) {
            String current = option.codec().display(value);
            for (String choice : choices) {
                boolean selected = choice.equalsIgnoreCase(current);
                McText button = McText.of(choice.toLowerCase(Locale.ROOT).replace('_', ' ')).color(
                    selected ? McColor.GREEN : McColor.GRAY);
                if (selected) {
                    button.bold();
                } else {
                    button.onClickRun(BASE + " set " + path + " " + choice).onHover("&eSet to &f" + choice);
                }
                line.append(McText.of("[").color(McColor.DARK_GRAY)).append(button)
                    .append(McText.of("] ").color(McColor.DARK_GRAY));
            }
        } else {
            String shown = option.display(value);
            McText valueText = McText.of(TextUtil.truncate(shown, VALUE_PREVIEW)).color(McColor.WHITE);
            if (!option.isSecret() && shown.length() > VALUE_PREVIEW) {
                valueText.onHover(shown);
            }
            String prefill = option.isSecret() ? "" : option.codec().display(value);
            line.append(valueText).append(" ")
                .append(button("[edit]", McColor.AQUA, null, "Click to edit " + path)
                    .onClickSuggest(BASE + " set " + path + " " + prefill));
            if (cfg.isOverridden(option)) {
                line.append(" ").append(McText.of("(set by environment variable)").color(McColor.GOLD));
            }
            if (option.defaultValue() instanceof List) {
                line.append(" ").append(button("[+]", McColor.GREEN, null, "Add an entry")
                    .onClickSuggest(BASE + " add " + path + " "));
            }
        }
        return line;
    }

    /**
     * The setting's name as shown on its row: the path below the section, with any parent keys in a dimmer color
     * (e.g. {@code kick.}{@code message}), so settings that share a leaf name such as {@code enabled} or
     * {@code message} can be told apart.
     */
    private McText keyLabel(ConfigOption<?> option) {
        String path = option.path();
        String section = option.section();
        String relative = path.length() > section.length() ? path.substring(section.length() + 1) : path;
        int split = relative.lastIndexOf('.') + 1;
        String hover = describe(option);
        McText label = McText.of(" ").color(McColor.YELLOW);
        if (split > 0) {
            label.append(McText.of(relative.substring(0, split)).color(McColor.GOLD).onHover(hover));
        }
        return label.append(McText.of(relative.substring(split)).color(McColor.YELLOW).onHover(hover));
    }

    private String describe(ConfigOption<?> option) {
        StringBuilder sb = new StringBuilder("&e").append(option.path()).append('\n');
        sb.append("&7").append(option.description().replace("\n", "\n&7")).append('\n');
        sb.append("&8Accepts: &7").append(option.codec().typeName()).append('\n');
        sb.append("&8Default: &7").append(option.isSecret() ? "(hidden)" : defaultText(option));
        if (option.requiresReconnect()) {
            sb.append("\n&6Changing this reconnects to Discord.");
        }
        return sb.toString();
    }

    private <T> String defaultText(ConfigOption<T> option) {
        String text = option.display(option.defaultValue());
        return TextUtil.truncate(text, 80);
    }

    private List<McText> helpPage() {
        List<McText> lines = new ArrayList<McText>();
        lines.add(header("Config commands"));
        lines.add(line(BASE, "open the menu"));
        lines.add(line(BASE + " <section> [page]", "show a section"));
        lines.add(line(BASE + " get <setting>", "show a value"));
        lines.add(line(BASE + " set <setting> <value>", "change a value"));
        lines.add(line(BASE + " add|remove <setting> <value>", "edit a list"));
        lines.add(line(BASE + " reset <setting>", "restore the default"));
        lines.add(gray("Settings use their file path, e.g. presence.text or chat.discord-format."));
        return lines;
    }

    private McText line(String command, String text) {
        return McText.empty().append(McText.of(" " + command).color(McColor.YELLOW).onClickSuggest(command))
            .append(McText.of(" - " + text).color(McColor.GRAY));
    }

    // ------------------------------------------------------------------ actions

    private void get(CommandSource source, String[] args) {
        ConfigOption<?> option = requireOption(source, args, 1);
        if (option == null) {
            return;
        }
        source.sendMessage(McText.of(option.path() + " = ").color(McColor.YELLOW)
            .append(McText.of(option.display(manager.get().get(option))).color(McColor.WHITE)));
    }

    private void set(CommandSource source, String[] args) {
        ConfigOption<?> option = requireOption(source, args, 1);
        if (option == null) {
            return;
        }
        if (args.length < 3) {
            source.sendMessage(error("Usage: " + BASE + " set " + option.path() + " <value>  (" + option.codec().typeName() + ")"));
            return;
        }
        String value = join(args, 2);
        try {
            ConfigManager.Result result = manager.set(option, value);
            confirm(source, option, result);
        } catch (ConfigException e) {
            source.sendMessage(error(e.getMessage()));
        }
    }

    private void reset(CommandSource source, String[] args) {
        ConfigOption<?> option = requireOption(source, args, 1);
        if (option == null) {
            return;
        }
        confirm(source, option, resetToDefault(option));
    }

    private <T> ConfigManager.Result resetToDefault(ConfigOption<T> option) {
        return manager.setValue(option, option.defaultValue());
    }

    @SuppressWarnings("unchecked")
    private void editList(CommandSource source, String[] args, boolean add) {
        ConfigOption<?> option = requireOption(source, args, 1);
        if (option == null) {
            return;
        }
        if (!(option.defaultValue() instanceof List)) {
            source.sendMessage(error(option.path() + " is not a list; use " + BASE + " set instead."));
            return;
        }
        if (args.length < 3) {
            source.sendMessage(error("Usage: " + BASE + " " + args[0] + " " + option.path() + " <value>"));
            return;
        }
        ConfigOption<List<String>> listOption = (ConfigOption<List<String>>) option;
        List<String> entries;
        try {
            entries = listOption.codec().parse(join(args, 2)); // validates and normalizes
        } catch (ConfigException e) {
            source.sendMessage(error(e.getMessage()));
            return;
        }
        List<String> updated = new ArrayList<String>(manager.get().fileValue(listOption));
        for (String entry : entries) {
            if (add) {
                if (!updated.contains(entry)) {
                    updated.add(entry);
                }
            } else {
                updated.remove(entry);
            }
        }
        confirm(source, listOption, manager.setValue(listOption, updated));
    }

    private void confirm(CommandSource source, ConfigOption<?> option, ConfigManager.Result result) {
        String shown = option.display(manager.get().get(option));
        McText message = McText.of("✔ ").color(McColor.GREEN)
            .append(McText.of(option.path() + " = ").color(McColor.YELLOW))
            .append(McText.of(TextUtil.truncate(shown, 60)).color(McColor.WHITE));
        if (result.changed().isEmpty()) {
            message.append(McText.of(" (unchanged)").color(McColor.GRAY));
        } else if (option.requiresReconnect()) {
            message.append(McText.of(" - saved, reconnecting to Discord...").color(McColor.GRAY));
        } else {
            message.append(McText.of(" - saved and applied").color(McColor.GRAY));
        }
        if (manager.get().isOverridden(option)) {
            message.append(McText.of(" (note: an environment variable overrides this value)").color(McColor.GOLD));
        }
        source.sendMessage(message);

        // Show the page the setting lives on so the next edit is one click away.
        List<ConfigOption<?>> siblings = Options.inSection(option.section());
        int page = siblings.indexOf(option) / PAGE_SIZE + 1;
        sendAll(source, sectionPage(option.section(), page));
    }

    private ConfigOption<?> requireOption(CommandSource source, String[] args, int index) {
        if (args.length <= index) {
            source.sendMessage(error("Which setting? Example: " + BASE + " " + args[0] + " presence.text"));
            return null;
        }
        ConfigOption<?> option = Options.byPath(args[index].toLowerCase(Locale.ROOT));
        if (option == null) {
            source.sendMessage(error("Unknown setting '" + args[index] + "'. Open " + BASE + " to browse them."));
        }
        return option;
    }

    // ------------------------------------------------------------------ tab completion

    public List<String> complete(String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length <= 1) {
            out.addAll(Arrays.asList("help", "get", "set", "add", "remove", "reset"));
            out.addAll(Options.sections());
            return filter(out, args.length == 0 ? "" : args[0]);
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        boolean takesPath = action.equals("get") || action.equals("set") || action.equals("reset")
            || action.equals("add") || action.equals("remove");
        if (args.length == 2 && takesPath) {
            for (ConfigOption<?> option : Options.all()) {
                boolean listOption = option.defaultValue() instanceof List;
                if ((action.equals("add") || action.equals("remove")) && !listOption) {
                    continue;
                }
                out.add(option.path());
            }
            return filter(out, args[1]);
        }
        if (args.length == 3 && action.equals("set")) {
            ConfigOption<?> option = Options.byPath(args[1].toLowerCase(Locale.ROOT));
            if (option != null) {
                out.addAll(option.codec().suggestions());
            }
            return filter(out, args[2]);
        }
        return out;
    }

    private static List<String> filter(List<String> candidates, String prefix) {
        List<String> out = new ArrayList<String>();
        String lower = prefix.toLowerCase(Locale.ROOT);
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(candidate);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ small helpers

    private static void sendAll(CommandSource source, List<McText> lines) {
        for (McText line : lines) {
            source.sendMessage(line);
        }
    }

    private static McText header(String title) {
        return McText.of("══ ").color(McColor.DARK_GRAY)
            .append(McText.of(title).color(McColor.GOLD).bold())
            .append(McText.of(" ══").color(McColor.DARK_GRAY));
    }

    private static McText gray(String text) {
        return McText.of(text).color(McColor.GRAY);
    }

    private static McText error(String text) {
        return McText.of("✘ " + text).color(McColor.RED);
    }

    private static McText button(String label, McColor color, String runCommand, String hover) {
        McText button = McText.of(label).color(color);
        if (runCommand != null) {
            button.onClickRun(runCommand);
        }
        return button.onHover("&7" + hover);
    }

    private static String join(String[] args, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (i > from) {
                sb.append(' ');
            }
            sb.append(args[i]);
        }
        return sb.toString();
    }
}
