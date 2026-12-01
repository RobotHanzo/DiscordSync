package dev.robothanzo.discordsync.core.util;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.UUID;

/** Builds the URL of a player's head image from a configurable template. */
public final class AvatarUrls {

    private AvatarUrls() {
    }

    /**
     * Fills {@code {uuid}}, {@code {uuid-nodash}}, {@code {name}} and {@code {identifier}} in the template.
     *
     * <p>{@code {identifier}} is the UUID without dashes for real (Mojang) accounts and the player name for
     * offline-mode players: their UUID is derived from the name (a version 3 UUID) and unknown to skin services,
     * whereas the name resolves to the right skin when the player is also a real account (or to the default skin
     * otherwise). The undashed form is Mojang's canonical one; services cache it per URL, and the dashed form was
     * seen serving a stale skin for an account whose undashed UUID and name both returned the current one.
     */
    public static String resolve(String template, UUID uuid, String name) {
        String undashed = uuid.toString().replace("-", "");
        String identifier = isOfflineUuid(uuid) ? name : undashed;
        return template
            .replace("{uuid-nodash}", undashed)
            .replace("{uuid}", uuid.toString())
            .replace("{name}", encode(name))
            .replace("{identifier}", encode(identifier));
    }

    /** Offline-mode servers derive UUIDs with {@code UUID.nameUUIDFromBytes}, which yields version 3. */
    public static boolean isOfflineUuid(UUID uuid) {
        return uuid.version() == 3;
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e); // UTF-8 is always supported
        }
    }
}
