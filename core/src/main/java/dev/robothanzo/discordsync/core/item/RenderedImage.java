package dev.robothanzo.discordsync.core.item;

/** A finished picture of an item, ready to be uploaded. */
public final class RenderedImage {

    private final String fileName;
    private final byte[] png;

    public RenderedImage(String fileName, byte[] png) {
        this.fileName = fileName;
        this.png = png;
    }

    public String fileName() {
        return fileName;
    }

    public byte[] png() {
        return png;
    }
}
