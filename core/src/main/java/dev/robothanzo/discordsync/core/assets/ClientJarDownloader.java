package dev.robothanzo.discordsync.core.assets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.robothanzo.discordsync.core.http.HttpTransport;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Fetches the official Minecraft client jar for a version from Mojang's launcher servers (the same files the
 * Minecraft launcher downloads), because the textures and the font used to draw items live there and not in the
 * server jar. The file is checked against the SHA-1 Mojang publishes and kept, so this happens once per version.
 */
public final class ClientJarDownloader {

    static final String MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    /** Only Mojang's own hosts are ever contacted, even if a (tampered) manifest pointed somewhere else. */
    private static final Set<String> TRUSTED_HOSTS = new HashSet<String>(Arrays.asList(
        "piston-meta.mojang.com", "piston-data.mojang.com", "launcher.mojang.com"));
    private static final Pattern SAFE_VERSION = Pattern.compile("[A-Za-z0-9._-]{1,40}");
    private static final long MAX_JSON_BYTES = 8L * 1024 * 1024;
    private static final long MAX_JAR_BYTES = 256L * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private ClientJarDownloader() {
    }

    /** Where the jar for a version is kept. */
    public static Path locate(Path directory, String version) {
        return directory.resolve("client-" + version + ".jar");
    }

    /**
     * Returns the client jar for the version, downloading it first when it is not there yet.
     *
     * @throws IOException with a message that explains what to do when the download cannot be completed
     */
    public static Path ensure(String version, Path directory, HttpTransport http, PlatformLogger logger)
        throws IOException {
        if (!SAFE_VERSION.matcher(version).matches()) {
            throw new IOException("unexpected Minecraft version \"" + version + "\"");
        }
        Path target = locate(directory, version);
        if (isUsable(target)) {
            return target;
        }
        Files.deleteIfExists(target); // a leftover that is not a valid zip

        logger.info("Downloading the Minecraft " + version + " client from Mojang to get its textures and font "
            + "(one time; set assets.download-client to false to stop this).");
        JsonNode manifest = readJson(http, MANIFEST_URL);
        String versionUrl = null;
        for (JsonNode entry : manifest.path("versions")) {
            if (version.equals(entry.path("id").asText())) {
                versionUrl = entry.path("url").asText();
                break;
            }
        }
        if (versionUrl == null) {
            throw new IOException("Mojang does not list Minecraft " + version);
        }
        JsonNode client = readJson(http, requireTrusted(versionUrl)).path("downloads").path("client");
        String jarUrl = requireTrusted(client.path("url").asText());
        String sha1 = client.path("sha1").asText().toLowerCase(Locale.ROOT);
        if (!sha1.matches("[0-9a-f]{40}")) {
            throw new IOException("Mojang's metadata for " + version + " has no checksum");
        }

        Files.createDirectories(directory);
        Path partial = directory.resolve("client-" + version + ".jar.part");
        try {
            int status = http.download(jarUrl, partial, MAX_JAR_BYTES);
            if (status < 200 || status >= 300) {
                throw new IOException("Mojang answered HTTP " + status + " for the client download");
            }
            String actual = sha1Of(partial);
            if (!actual.equals(sha1)) {
                throw new IOException("the downloaded client jar failed its checksum (expected " + sha1 + ", got "
                    + actual + ")");
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
        logger.info("Minecraft " + version + " client saved as " + target.getFileName() + ".");
        return target;
    }

    private static boolean isUsable(Path jar) {
        if (!Files.isRegularFile(jar)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return zip.getEntry("assets/minecraft/textures/font/ascii.png") != null
                || zip.getEntry("assets/minecraft/font/default.json") != null;
        } catch (IOException e) {
            return false;
        }
    }

    private static JsonNode readJson(HttpTransport http, String url) throws IOException {
        HttpTransport.BinaryResponse response = http.get(url, MAX_JSON_BYTES);
        if (!response.isSuccess()) {
            throw new IOException("Mojang answered HTTP " + response.status() + " for " + url);
        }
        return JSON.readTree(new String(response.body(), StandardCharsets.UTF_8));
    }

    /** Accepts only https URLs on Mojang's hosts. */
    static String requireTrusted(String url) throws IOException {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IOException("malformed URL in Mojang's metadata: " + url, e);
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !TRUSTED_HOSTS.contains(host)) {
            throw new IOException("refusing to download from " + host);
        }
        return url;
    }

    private static String sha1Of(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("this Java runtime has no SHA-1", e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] chunk = new byte[16 * 1024];
            int n;
            while ((n = in.read(chunk)) > 0) {
                digest.update(chunk, 0, n);
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}
