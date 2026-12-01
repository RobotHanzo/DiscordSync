package dev.robothanzo.discordsync.core.config;

/** How an image that is not square is placed on a (square) map. */
public enum ImageFit {
    /** Shrink so the whole image is visible; the rest of the map stays blank. */
    FIT,
    /** Fill the whole map and cut off whatever sticks out. */
    FILL,
    /** Stretch to the square, distorting the picture. */
    STRETCH
}
