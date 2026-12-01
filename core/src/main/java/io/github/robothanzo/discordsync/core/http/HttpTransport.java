package io.github.robothanzo.discordsync.core.http;

import java.io.IOException;

/** A tiny HTTP abstraction so webhook delivery can be tested without a network. */
public interface HttpTransport {

    /** The parts of a response the webhook client cares about. */
    final class Response {
        private final int status;
        private final String body;
        private final String retryAfter;

        public Response(int status, String body, String retryAfter) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.retryAfter = retryAfter;
        }

        public int status() {
            return status;
        }

        public String body() {
            return body;
        }

        /** The {@code Retry-After} header value, or {@code null}. */
        public String retryAfter() {
            return retryAfter;
        }

        public boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }

    /** POSTs a JSON body to the URL. */
    Response postJson(String url, String json) throws IOException;
}
