package io.github.robothanzo.discordsync.core.config;

import io.github.robothanzo.discordsync.core.platform.PlatformLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Owns the config file: loads it, validates changes, writes them back atomically, notifies listeners and
 * (optionally) watches the file so manual edits are applied automatically.
 */
public final class ConfigManager {

    /** Environment variable that overrides {@code discord.token}. */
    public static final String TOKEN_ENV = "DISCORDSYNC_TOKEN";

    /** Receives every successful change of the effective configuration. */
    public interface Listener {
        void onConfigChanged(DiscordSyncConfig previous, DiscordSyncConfig current, Set<ConfigOption<?>> changed);
    }

    /** The result of a reload or edit. */
    public static final class Result {
        private final boolean ok;
        private final List<String> problems;
        private final List<String> warnings;
        private final Set<ConfigOption<?>> changed;

        Result(boolean ok, List<String> problems, List<String> warnings, Set<ConfigOption<?>> changed) {
            this.ok = ok;
            this.problems = problems;
            this.warnings = warnings;
            this.changed = changed;
        }

        public boolean isOk() {
            return ok;
        }

        /** Why the change was rejected; empty when {@link #isOk()}. */
        public List<String> problems() {
            return problems;
        }

        public List<String> warnings() {
            return warnings;
        }

        /** Options whose value actually changed. */
        public Set<ConfigOption<?>> changed() {
            return changed;
        }
    }

    private final Path file;
    private final String version;
    private final PlatformLogger logger;
    private final Map<String, String> environment;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    private volatile DiscordSyncConfig current = DiscordSyncConfig.defaults();
    private String lastKnownContent = "";
    private volatile Thread watcherThread;

    public ConfigManager(Path file, String version, PlatformLogger logger, Map<String, String> environment) {
        this.file = file;
        this.version = version;
        this.logger = logger;
        this.environment = environment;
    }

    public Path file() {
        return file;
    }

    public DiscordSyncConfig get() {
        return current;
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    // ------------------------------------------------------------------ loading

    /**
     * Loads the file, creating it with defaults when absent. Never throws for a bad file: the problems are
     * logged and the defaults stay active so the server still starts; fix the file and it reloads.
     */
    public synchronized Result load() {
        if (!Files.exists(file)) {
            DiscordSyncConfig fresh = DiscordSyncConfig.defaults().withOverrides(overrides());
            current = fresh;
            writeFile(DiscordSyncConfig.defaults());
            logger.info("Created a default config at " + file + " - set discord.token and discord.chat-channel-id.");
            return new Result(true, Collections.<String>emptyList(), Collections.<String>emptyList(),
                Collections.<ConfigOption<?>>emptySet());
        }
        return reloadLocked(false);
    }

    /** Re-reads the file. On error the previous configuration stays active. */
    public Result reload() {
        Result result;
        DiscordSyncConfig before;
        synchronized (this) {
            before = current;
            result = reloadLocked(true);
        }
        if (result.isOk() && !result.changed().isEmpty()) {
            fire(before, current, result.changed());
        }
        return result;
    }

    private Result reloadLocked(boolean keepPreviousOnError) {
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return failure("could not read " + file + ": " + e.getMessage(), keepPreviousOnError);
        }
        ConfigFormat.ParseResult parsed;
        try {
            parsed = ConfigFormat.parse(text);
        } catch (ConfigException e) {
            return failure(e.problems(), keepPreviousOnError);
        }
        DiscordSyncConfig next = parsed.config().withOverrides(overrides());
        Set<ConfigOption<?>> changed = next.changedFrom(current);
        current = next;
        lastKnownContent = text;
        for (String warning : parsed.warnings()) {
            logger.warn("config: " + warning);
        }
        if (!parsed.isComplete()) {
            // New options were added since the file was written: add them (with their comments).
            backup();
            writeFile(parsed.config());
            logger.info("Updated " + file.getFileName() + " with new options.");
        }
        return new Result(true, Collections.<String>emptyList(), parsed.warnings(), changed);
    }

    private Result failure(String problem, boolean keepPrevious) {
        return failure(Collections.singletonList(problem), keepPrevious);
    }

    private Result failure(List<String> problems, boolean keepPrevious) {
        for (String problem : problems) {
            logger.error("config: " + problem);
        }
        if (keepPrevious) {
            logger.warn("config: keeping the previous configuration until the file is fixed.");
        } else {
            current = DiscordSyncConfig.defaults().withOverrides(overrides());
            logger.warn("config: using default settings (Discord is disabled) until the file is fixed.");
        }
        return new Result(false, new ArrayList<String>(problems), Collections.<String>emptyList(),
            Collections.<ConfigOption<?>>emptySet());
    }

    // ------------------------------------------------------------------ editing

    /** Parses and applies one setting typed by a user, saves it and notifies listeners. */
    public <T> Result set(ConfigOption<T> option, String input) throws ConfigException {
        T value;
        try {
            value = option.codec().parse(input);
        } catch (ConfigException e) {
            throw new ConfigException(option.path() + ": " + e.getMessage());
        }
        return setValue(option, value);
    }

    /** Applies one already-typed setting. */
    public <T> Result setValue(ConfigOption<T> option, T value) {
        DiscordSyncConfig before;
        DiscordSyncConfig next;
        Set<ConfigOption<?>> changed;
        synchronized (this) {
            before = current;
            DiscordSyncConfig fileConfig = before.with(option, value);
            // Environment overrides stay in effect but are never written to the file.
            next = fileConfig.withOverrides(overridesOf(before));
            changed = next.changedFrom(before);
            current = next;
            writeFile(fileConfig);
        }
        if (!changed.isEmpty()) {
            fire(before, next, changed);
        }
        return new Result(true, Collections.<String>emptyList(), Collections.<String>emptyList(), changed);
    }

    private Map<String, Object> overridesOf(DiscordSyncConfig config) {
        Map<String, Object> map = new HashMap<String, Object>();
        for (ConfigOption<?> option : Options.all()) {
            if (config.isOverridden(option)) {
                map.put(option.path(), config.get(option));
            }
        }
        return map;
    }

    private Map<String, Object> overrides() {
        Map<String, Object> map = new HashMap<String, Object>();
        String token = environment.get(TOKEN_ENV);
        if (token != null && !token.trim().isEmpty()) {
            map.put(Options.TOKEN.path(), token.trim());
        }
        return map;
    }

    private void fire(DiscordSyncConfig previous, DiscordSyncConfig now, Set<ConfigOption<?>> changed) {
        for (Listener listener : listeners) {
            try {
                listener.onConfigChanged(previous, now, changed);
            } catch (RuntimeException e) {
                logger.error("A config listener failed", e);
            }
        }
    }

    // ------------------------------------------------------------------ file IO

    private void backup() {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            logger.warn("config: could not write a backup copy: " + e.getMessage());
        }
    }

    private void writeFile(DiscordSyncConfig config) {
        String text = ConfigFormat.render(config, version);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, text.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            lastKnownContent = text;
        } catch (IOException e) {
            logger.error("Could not save " + file, e);
        }
    }

    // ------------------------------------------------------------------ watching

    /** Starts applying manual edits of the file automatically. Idempotent. */
    public synchronized void startWatching() {
        if (watcherThread != null) {
            return;
        }
        final WatchService service;
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            service = dir.getFileSystem().newWatchService();
            dir.register(service, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY);
        } catch (IOException e) {
            logger.warn("config: cannot watch the config file for changes: " + e.getMessage());
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                watchLoop(service);
            }
        }, "DiscordSync-ConfigWatcher");
        thread.setDaemon(true);
        watcherThread = thread;
        thread.start();
    }

    public synchronized void stopWatching() {
        Thread thread = watcherThread;
        watcherThread = null;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void watchLoop(WatchService service) {
        String fileName = file.getFileName().toString();
        long dirtySince = 0;
        try {
            while (!Thread.currentThread().isInterrupted() && watcherThread == Thread.currentThread()) {
                WatchKey key = service.poll(300, TimeUnit.MILLISECONDS);
                if (key != null) {
                    for (WatchEvent<?> event : key.pollEvents()) {
                        Object context = event.context();
                        if (context != null && context.toString().equals(fileName)) {
                            dirtySince = System.nanoTime();
                        }
                    }
                    key.reset();
                }
                // Editors often write in several steps; wait until the file has been quiet for a moment.
                if (dirtySince != 0 && System.nanoTime() - dirtySince > TimeUnit.MILLISECONDS.toNanos(700)) {
                    dirtySince = 0;
                    applyExternalEdit();
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                service.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        }
    }

    private void applyExternalEdit() {
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        synchronized (this) {
            if (text.equals(lastKnownContent)) {
                return; // our own write, or a no-op save
            }
        }
        logger.info("config: " + file.getFileName() + " changed on disk, reloading...");
        Result result = reload();
        if (result.isOk()) {
            if (result.changed().isEmpty()) {
                logger.info("config: reloaded, no effective changes.");
            } else {
                Set<String> paths = new LinkedHashSet<String>();
                for (ConfigOption<?> option : result.changed()) {
                    paths.add(option.path());
                }
                logger.info("config: applied changes to " + paths);
            }
        } else {
            synchronized (this) {
                lastKnownContent = text; // do not re-report the same broken content
            }
        }
    }
}
