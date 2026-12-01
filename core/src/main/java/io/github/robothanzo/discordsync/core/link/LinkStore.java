package io.github.robothanzo.discordsync.core.link;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.robothanzo.discordsync.core.platform.PlatformLogger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persists Minecraft &lt;-&gt; Discord links in a small JSON file. Thread-safe. */
public final class LinkStore {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int FORMAT_VERSION = 1;

    private final Path file;
    private final PlatformLogger logger;
    private final Map<UUID, LinkedAccount> byUuid = new LinkedHashMap<UUID, LinkedAccount>();
    private final Map<String, LinkedAccount> byDiscord = new HashMap<String, LinkedAccount>();

    public LinkStore(Path file, PlatformLogger logger) {
        this.file = file;
        this.logger = logger;
    }

    /** Loads the file if it exists. A corrupt file is preserved as {@code .corrupt} and the store starts empty. */
    public synchronized void load() {
        byUuid.clear();
        byDiscord.clear();
        if (!Files.exists(file)) {
            return;
        }
        try {
            JsonNode root = JSON.readTree(Files.readAllBytes(file));
            JsonNode links = root == null ? null : root.get("links");
            if (links != null && links.isArray()) {
                for (JsonNode node : links) {
                    LinkedAccount account = new LinkedAccount(
                        UUID.fromString(node.get("uuid").asText()),
                        node.path("name").asText(""),
                        node.get("discordId").asText(),
                        node.path("linkedAt").asLong(0));
                    index(account);
                }
            }
            logger.info("Loaded " + byUuid.size() + " linked account(s).");
        } catch (IOException | RuntimeException e) {
            logger.error("Could not read " + file + "; starting with no links. The old file was kept as .corrupt", e);
            byUuid.clear();
            byDiscord.clear();
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt"),
                    StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // best effort
            }
        }
    }

    private void index(LinkedAccount account) {
        byUuid.put(account.uuid(), account);
        byDiscord.put(account.discordId(), account);
    }

    public synchronized Optional<LinkedAccount> byUuid(UUID uuid) {
        return Optional.ofNullable(byUuid.get(uuid));
    }

    public synchronized Optional<LinkedAccount> byDiscordId(String discordId) {
        return Optional.ofNullable(byDiscord.get(discordId));
    }

    /** Looks up by the last known player name, case-insensitively. */
    public synchronized Optional<LinkedAccount> byName(String name) {
        for (LinkedAccount account : byUuid.values()) {
            if (account.name().equalsIgnoreCase(name)) {
                return Optional.of(account);
            }
        }
        return Optional.empty();
    }

    public synchronized List<LinkedAccount> all() {
        return new ArrayList<LinkedAccount>(byUuid.values());
    }

    public synchronized int size() {
        return byUuid.size();
    }

    /** Adds or replaces a link and saves. */
    public synchronized void put(LinkedAccount account) {
        LinkedAccount previous = byUuid.get(account.uuid());
        if (previous != null) {
            byDiscord.remove(previous.discordId());
        }
        index(account);
        save();
    }

    /** Removes the link of a Minecraft account; returns it if there was one. */
    public synchronized Optional<LinkedAccount> remove(UUID uuid) {
        LinkedAccount removed = byUuid.remove(uuid);
        if (removed == null) {
            return Optional.empty();
        }
        byDiscord.remove(removed.discordId());
        save();
        return Optional.of(removed);
    }

    /** Keeps the stored name current when a player renames; saves only when it changed. */
    public synchronized void refreshName(UUID uuid, String currentName) {
        LinkedAccount existing = byUuid.get(uuid);
        if (existing != null && !existing.name().equals(currentName)) {
            index(existing.withName(currentName));
            save();
        }
    }

    private void save() {
        ObjectNode root = JSON.createObjectNode();
        root.put("version", FORMAT_VERSION);
        ArrayNode links = root.putArray("links");
        for (LinkedAccount account : byUuid.values()) {
            ObjectNode node = links.addObject();
            node.put("uuid", account.uuid().toString());
            node.put("name", account.name());
            node.put("discordId", account.discordId());
            node.put("linkedAt", account.linkedAtMillis());
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root)
                .getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            logger.error("Could not save " + file, e);
        }
    }

    /** Normalizes a player name for case-insensitive comparisons. */
    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
