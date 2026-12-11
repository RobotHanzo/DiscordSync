package dev.robothanzo.discordsync.core.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;

/** {@link HttpTransport} on {@link HttpURLConnection}: no extra dependency and identical on every Java version. */
public final class JdkHttpTransport implements HttpTransport {

    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int READ_TIMEOUT_MILLIS = 15_000;
    private static final int ERROR_BODY_LIMIT = 64 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String userAgent;

    public JdkHttpTransport(String userAgent) {
        this.userAgent = userAgent;
    }

    @Override
    public Response postJson(String url, String json) throws IOException {
        return post(url, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Response postMultipart(String url, String payloadJson, List<FilePart> files) throws IOException {
        String boundary = "DiscordSync" + Long.toHexString(RANDOM.nextLong()) + Long.toHexString(RANDOM.nextLong());
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeAscii(body, "--" + boundary + "\r\n");
        writeAscii(body, "Content-Disposition: form-data; name=\"payload_json\"\r\n");
        writeAscii(body, "Content-Type: application/json; charset=utf-8\r\n\r\n");
        body.write(payloadJson.getBytes(StandardCharsets.UTF_8));
        writeAscii(body, "\r\n");
        for (int i = 0; i < files.size(); i++) {
            FilePart file = files.get(i);
            writeAscii(body, "--" + boundary + "\r\n");
            writeAscii(body, "Content-Disposition: form-data; name=\"files[" + i + "]\"; filename=\""
                + headerSafe(file.fileName()) + "\"\r\n");
            writeAscii(body, "Content-Type: " + headerSafe(file.contentType()) + "\r\n\r\n");
            body.write(file.data());
            writeAscii(body, "\r\n");
        }
        writeAscii(body, "--" + boundary + "--\r\n");
        return post(url, "multipart/form-data; boundary=" + boundary, body.toByteArray());
    }

    private Response post(String url, String contentType, byte[] payload) throws IOException {
        HttpURLConnection connection = open(url);
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", contentType);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            byte[] text = stream == null ? new byte[0] : readUpTo(stream, ERROR_BODY_LIMIT, false);
            return new Response(status, new String(text, StandardCharsets.UTF_8), connection.getHeaderField("Retry-After"));
        } finally {
            connection.disconnect();
        }
    }

    @Override
    public BinaryResponse get(String url, long maxBytes) throws IOException {
        HttpURLConnection connection = open(url);
        try {
            connection.setRequestMethod("GET");
            int status = connection.getResponseCode();
            if (status >= 400) {
                InputStream error = connection.getErrorStream();
                return new BinaryResponse(status, error == null ? new byte[0] : readUpTo(error, ERROR_BODY_LIMIT, false));
            }
            rejectOversized(connection, maxBytes);
            try (InputStream in = connection.getInputStream()) {
                return new BinaryResponse(status, readUpTo(in, maxBytes, true));
            }
        } finally {
            connection.disconnect();
        }
    }

    @Override
    public int download(String url, Path target, long maxBytes) throws IOException {
        return download(url, target, maxBytes, null);
    }

    @Override
    public int download(String url, Path target, long maxBytes, DownloadProgress progress) throws IOException {
        HttpURLConnection connection = open(url);
        try {
            connection.setRequestMethod("GET");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                return status;
            }
            rejectOversized(connection, maxBytes);
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            long announced = connection.getContentLengthLong();
            long total = 0;
            try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(target)) {
                byte[] chunk = new byte[16 * 1024];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    total += n;
                    if (total > maxBytes) {
                        throw new IOException("the download is larger than the allowed " + maxBytes + " bytes");
                    }
                    out.write(chunk, 0, n);
                    if (progress != null) {
                        progress.onProgress(total, announced);
                    }
                }
            }
            return status;
        } finally {
            connection.disconnect();
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Opens a connection, refusing anything but http(s): {@code file:} and {@code jar:} URLs must never get through. */
    private HttpURLConnection open(String url) throws IOException {
        URL parsed = new URL(url);
        String protocol = parsed.getProtocol();
        if (!"https".equalsIgnoreCase(protocol) && !"http".equalsIgnoreCase(protocol)) {
            throw new IOException("unsupported URL scheme: " + protocol);
        }
        HttpURLConnection connection = (HttpURLConnection) parsed.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        connection.setReadTimeout(READ_TIMEOUT_MILLIS);
        connection.setRequestProperty("User-Agent", userAgent);
        return connection;
    }

    private static void rejectOversized(HttpURLConnection connection, long maxBytes) throws IOException {
        long declared = connection.getContentLengthLong();
        if (declared > maxBytes) {
            throw new IOException("the response is " + declared + " bytes, larger than the allowed " + maxBytes);
        }
    }

    /** Reads at most {@code limit} bytes; past it, throws when {@code strict} and silently truncates otherwise. */
    private static byte[] readUpTo(InputStream in, long limit, boolean strict) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(chunk)) > 0) {
            total += n;
            if (total > limit) {
                if (strict) {
                    throw new IOException("the response is larger than the allowed " + limit + " bytes");
                }
                buffer.write(chunk, 0, (int) (n - (total - limit)));
                break;
            }
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.US_ASCII));
    }

    /** Header values cannot contain quotes or line breaks; replacing them keeps a file name from injecting headers. */
    static String headerSafe(String value) {
        return value.replace('"', '\'').replace('\r', ' ').replace('\n', ' ');
    }
}
