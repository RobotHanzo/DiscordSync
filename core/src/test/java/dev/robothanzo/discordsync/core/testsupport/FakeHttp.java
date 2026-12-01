package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.http.HttpTransport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** An {@link HttpTransport} that records POSTs, answers with a configurable status and serves canned GET bodies. */
public final class FakeHttp implements HttpTransport {

    public static final class Request {
        public final String url;
        public final String json;
        public final List<FilePart> files;

        Request(String url, String json, List<FilePart> files) {
            this.url = url;
            this.json = json;
            this.files = files;
        }
    }

    public final List<Request> requests = new CopyOnWriteArrayList<Request>();
    public final List<String> gets = new CopyOnWriteArrayList<String>();
    /** What GET and download answer for a URL; anything not listed is a 404. */
    public final Map<String, byte[]> resources = new ConcurrentHashMap<String, byte[]>();
    public volatile int status = 204;
    public volatile String responseBody = "";

    public FakeHttp serve(String url, byte[] body) {
        resources.put(url, body);
        return this;
    }

    public FakeHttp serve(String url, String body) {
        return serve(url, body.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Response postJson(String url, String json) throws IOException {
        requests.add(new Request(url, json, Collections.<FilePart>emptyList()));
        return new Response(status, responseBody, null);
    }

    @Override
    public Response postMultipart(String url, String payloadJson, List<FilePart> files) throws IOException {
        requests.add(new Request(url, payloadJson, files));
        return new Response(status, responseBody, null);
    }

    @Override
    public BinaryResponse get(String url, long maxBytes) throws IOException {
        gets.add(url);
        byte[] body = resources.get(url);
        if (body == null) {
            return new BinaryResponse(404, new byte[0]);
        }
        if (body.length > maxBytes) {
            throw new IOException("the response is larger than the allowed " + maxBytes + " bytes");
        }
        return new BinaryResponse(200, body);
    }

    @Override
    public int download(String url, Path target, long maxBytes) throws IOException {
        gets.add(url);
        byte[] body = resources.get(url);
        if (body == null) {
            return 404;
        }
        if (body.length > maxBytes) {
            throw new IOException("the download is larger than the allowed " + maxBytes + " bytes");
        }
        Files.write(target, body);
        return 200;
    }

    /** Waits (up to five seconds) until at least {@code count} requests arrived. */
    public void awaitRequests(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (requests.size() < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        if (requests.size() < count) {
            throw new AssertionError("expected " + count + " webhook request(s) but got " + requests.size());
        }
    }
}
