package io.github.robothanzo.discordsync.core.platform;

/** The interesting bits of a crash report file, for the Discord crash alert. */
public final class CrashReportSummary {

    private final String fileName;
    private final String description;
    private final String exception;

    public CrashReportSummary(String fileName, String description, String exception) {
        this.fileName = fileName == null ? "" : fileName;
        this.description = description == null ? "" : description;
        this.exception = exception == null ? "" : exception;
    }

    public String fileName() {
        return fileName;
    }

    /** The report's "Description:" line, e.g. {@code Exception in server tick loop}. */
    public String description() {
        return description;
    }

    /** The first line of the exception, e.g. {@code java.lang.OutOfMemoryError: Java heap space}. */
    public String exception() {
        return exception;
    }
}
