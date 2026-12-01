package dev.robothanzo.discordsync.core.testsupport;

import dev.robothanzo.discordsync.core.http.HttpTransport;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** An {@link HttpTransport} that records POSTs and answers with a configurable status. */
public final class FakeHttp implements HttpTransport {

    public static final class Request {
        public final String url;
        public final String json;

        Request(String url, String json) {
            this.url = url;
            this.json = json;
        }
    }

    public final List<Request> requests = new CopyOnWriteArrayList<Request>();
    public volatile int status = 204;
    public volatile String responseBody = "";

    @Override
    public Response postJson(String url, String json) throws IOException {
        requests.add(new Request(url, json));
        return new Response(status, responseBody, null);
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
