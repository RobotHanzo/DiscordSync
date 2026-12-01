package io.github.robothanzo.discordsync.core.link;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

/**
 * Creates and redeems one-time link codes. Linking works from either side:
 * <ul>
 *   <li>a player runs {@code /discord link} in game, gets a code and redeems it with {@code /link <code>} in Discord;</li>
 *   <li>a Discord user runs {@code /link} (no code), gets a code and redeems it with {@code /discord link <code>} in game.</li>
 * </ul>
 */
public final class LinkManager {

    /** Called after a link is created or removed (role sync, logging, ...). */
    public interface Listener {
        void onLinked(LinkedAccount account);

        void onUnlinked(LinkedAccount account);
    }

    /** Characters without look-alikes (no I, O, 0, 1) so codes are easy to read out and type. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final int MAX_FAILURES = 5;
    private static final long FAILURE_WINDOW_MILLIS = TimeUnit.MINUTES.toMillis(1);

    private static final class Pending {
        final boolean fromMinecraft;
        final UUID uuid;
        final String name;
        final String discordId;
        final long expiresAtMillis;

        Pending(boolean fromMinecraft, UUID uuid, String name, String discordId, long expiresAtMillis) {
            this.fromMinecraft = fromMinecraft;
            this.uuid = uuid;
            this.name = name;
            this.discordId = discordId;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    private final LinkStore store;
    private final Clock clock;
    private final IntSupplier expiryMinutes;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Pending> pending = new HashMap<String, Pending>();
    private final Map<String, Deque<Long>> failures = new HashMap<String, Deque<Long>>();
    private final AtomicReference<Listener> listener = new AtomicReference<Listener>();

    public LinkManager(LinkStore store, Clock clock, IntSupplier expiryMinutes) {
        this.store = store;
        this.clock = clock;
        this.expiryMinutes = expiryMinutes;
    }

    public LinkStore store() {
        return store;
    }

    public void setListener(Listener l) {
        listener.set(l);
    }

    // ------------------------------------------------------------------ creating codes

    /** Starts a link from the Minecraft side. Any earlier code of that player is replaced. */
    public synchronized String createMinecraftCode(UUID uuid, String name) {
        purgeExpired();
        removeWhere(true, uuid.toString());
        String code = newCode();
        pending.put(code, new Pending(true, uuid, name, null, expiry()));
        return code;
    }

    /** Starts a link from the Discord side. Any earlier code of that user is replaced. */
    public synchronized String createDiscordCode(String discordId) {
        purgeExpired();
        removeWhere(false, discordId);
        String code = newCode();
        pending.put(code, new Pending(false, null, null, discordId, expiry()));
        return code;
    }

    /** The player's still-valid code, if they have asked for one (reused for repeated login attempts). */
    public synchronized Optional<String> activeMinecraftCode(UUID uuid) {
        purgeExpired();
        for (Map.Entry<String, Pending> entry : pending.entrySet()) {
            if (entry.getValue().fromMinecraft && entry.getValue().uuid.equals(uuid)) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ redeeming codes

    /** A Discord user redeems a code that was created in game. */
    public LinkResult redeemFromDiscord(String rawCode, String discordId) {
        LinkResult result;
        synchronized (this) {
            result = redeem(rawCode, "discord:" + discordId, true, null, null, discordId);
        }
        notifyLinked(result);
        return result;
    }

    /** A player redeems a code that was created in Discord. */
    public LinkResult redeemFromMinecraft(String rawCode, UUID uuid, String name) {
        LinkResult result;
        synchronized (this) {
            result = redeem(rawCode, "mc:" + uuid, false, uuid, name, null);
        }
        notifyLinked(result);
        return result;
    }

    private LinkResult redeem(String rawCode, String throttleKey, boolean redeemerIsDiscord, UUID redeemerUuid,
                              String redeemerName, String redeemerDiscordId) {
        purgeExpired();
        if (isThrottled(throttleKey)) {
            return LinkResult.failure(LinkResult.Status.THROTTLED);
        }
        String code = normalize(rawCode);
        Pending p = pending.get(code);
        // A Discord user can only redeem codes made in game, and a player only codes made in Discord.
        if (p == null || p.fromMinecraft != redeemerIsDiscord) {
            recordFailure(throttleKey);
            return LinkResult.failure(LinkResult.Status.INVALID_CODE);
        }

        UUID uuid = redeemerIsDiscord ? p.uuid : redeemerUuid;
        String name = redeemerIsDiscord ? p.name : redeemerName;
        String discordId = redeemerIsDiscord ? redeemerDiscordId : p.discordId;

        Optional<LinkedAccount> existingByMc = store.byUuid(uuid);
        if (existingByMc.isPresent() && !existingByMc.get().discordId().equals(discordId)) {
            return LinkResult.failure(LinkResult.Status.MINECRAFT_ALREADY_LINKED);
        }
        Optional<LinkedAccount> existingByDiscord = store.byDiscordId(discordId);
        if (existingByDiscord.isPresent() && !existingByDiscord.get().uuid().equals(uuid)) {
            return LinkResult.failure(LinkResult.Status.DISCORD_ALREADY_LINKED);
        }

        pending.remove(code);
        failures.remove(throttleKey);
        LinkedAccount account = new LinkedAccount(uuid, name, discordId, clock.millis());
        store.put(account);
        return LinkResult.success(account);
    }

    private void notifyLinked(LinkResult result) {
        Listener l = listener.get();
        if (l != null && result.isSuccess()) {
            l.onLinked(result.account());
        }
    }

    // ------------------------------------------------------------------ unlinking

    public Optional<LinkedAccount> unlinkMinecraft(UUID uuid) {
        Optional<LinkedAccount> removed = store.remove(uuid);
        notifyUnlinked(removed);
        return removed;
    }

    public Optional<LinkedAccount> unlinkDiscord(String discordId) {
        Optional<LinkedAccount> account = store.byDiscordId(discordId);
        return account.isPresent() ? unlinkMinecraft(account.get().uuid()) : Optional.<LinkedAccount>empty();
    }

    private void notifyUnlinked(Optional<LinkedAccount> removed) {
        Listener l = listener.get();
        if (l != null && removed.isPresent()) {
            l.onUnlinked(removed.get());
        }
    }

    // ------------------------------------------------------------------ internals

    private long expiry() {
        return clock.millis() + TimeUnit.MINUTES.toMillis(expiryMinutes.getAsInt());
    }

    private String newCode() {
        while (true) {
            StringBuilder sb = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) {
                sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            String code = sb.toString();
            if (!pending.containsKey(code)) {
                return code;
            }
        }
    }

    static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "");
    }

    private void purgeExpired() {
        long now = clock.millis();
        Iterator<Map.Entry<String, Pending>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().expiresAtMillis <= now) {
                it.remove();
            }
        }
    }

    private void removeWhere(boolean fromMinecraft, String id) {
        Iterator<Map.Entry<String, Pending>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Pending p = it.next().getValue();
            String owner = p.fromMinecraft ? String.valueOf(p.uuid) : p.discordId;
            if (p.fromMinecraft == fromMinecraft && owner.equals(id)) {
                it.remove();
            }
        }
    }

    private boolean isThrottled(String key) {
        Deque<Long> times = failures.get(key);
        if (times == null) {
            return false;
        }
        long cutoff = clock.millis() - FAILURE_WINDOW_MILLIS;
        while (!times.isEmpty() && times.peekFirst() < cutoff) {
            times.removeFirst();
        }
        return times.size() >= MAX_FAILURES;
    }

    private void recordFailure(String key) {
        Deque<Long> times = failures.get(key);
        if (times == null) {
            times = new ArrayDeque<Long>();
            failures.put(key, times);
        }
        times.addLast(clock.millis());
    }
}
