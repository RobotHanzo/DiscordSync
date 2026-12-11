package dev.robothanzo.discordsync.core.http;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** A tiny HTTP abstraction so webhook delivery and downloads can be tested without a network. */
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

    /** A response with a binary body (an image, a JSON document being read in full). */
    final class BinaryResponse {
        private final int status;
        private final byte[] body;

        public BinaryResponse(int status, byte[] body) {
            this.status = status;
            this.body = body == null ? new byte[0] : body;
        }

        public int status() {
            return status;
        }

        public byte[] body() {
            return body;
        }

        public boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }

    /** A file sent as one part of a multipart upload. */
    final class FilePart {
        private final String fileName;
        private final String contentType;
        private final byte[] data;

        public FilePart(String fileName, String contentType, byte[] data) {
            this.fileName = fileName;
            this.contentType = contentType;
            this.data = data;
        }

        public String fileName() {
            return fileName;
        }

        public String contentType() {
            return contentType;
        }

        public byte[] data() {
            return data;
        }
    }

    /** POSTs a JSON body to the URL. */
    Response postJson(String url, String json) throws IOException;

    /**
     * POSTs {@code multipart/form-data}: the JSON document as the {@code payload_json} field and each file as
     * {@code files[n]}, which is how Discord takes a message with attachments.
     */
    Response postMultipart(String url, String payloadJson, List<FilePart> files) throws IOException;

    /**
     * GETs a small resource into memory. Throws when the body is longer than {@code maxBytes}, so a hostile or
     * broken server cannot make the Minecraft server run out of memory.
     */
    BinaryResponse get(String url, long maxBytes) throws IOException;

    /**
     * GETs a large resource straight into {@code target}. Nothing is written unless the answer is a 2xx. Throws
     * when the body is longer than {@code maxBytes}.
     *
     * @return the HTTP status
     */
    int download(String url, Path target, long maxBytes) throws IOException;

    /** Told how far a {@linkplain #download(String, Path, long, DownloadProgress) download} has come. */
    interface DownloadProgress {
        /**
         * @param downloaded the bytes written so far
         * @param total      the size the server announced, or a negative number when it did not say
         */
        void onProgress(long downloaded, long total);
    }

    /**
     * Like {@link #download(String, Path, long)}, and tells {@code progress} how far it has come while the body arrives
     * (called on the calling thread, after each piece that was written). A transport that cannot tell does not, and
     * the download still works.
     */
    default int download(String url, Path target, long maxBytes, DownloadProgress progress) throws IOException {
        return download(url, target, maxBytes);
    }
}
