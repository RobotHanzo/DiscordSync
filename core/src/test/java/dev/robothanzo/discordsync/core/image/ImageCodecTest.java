package dev.robothanzo.discordsync.core.image;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageCodecTest {

    private static byte[] png(int w, int h, int argb) throws IOException {
        int[] pixels = new int[w * h];
        java.util.Arrays.fill(pixels, argb);
        return ImageCodec.encodePng(pixels, w, h);
    }

    @Test
    void aPngSurvivesAnEncodeDecodeRoundTripIncludingTransparency() throws Exception {
        int[] pixels = {0xFFFF0000, 0x8000FF00, 0x000000FF, 0xFFFFFFFF};

        ImageCodec.Pixels decoded = ImageCodec.decode(ImageCodec.encodePng(pixels, 2, 2), 0, 1000);

        assertThat(decoded.width()).isEqualTo(2);
        assertThat(decoded.height()).isEqualTo(2);
        assertThat(decoded.argb()[0]).isEqualTo(0xFFFF0000);
        assertThat(decoded.argb()[1]).isEqualTo(0x8000FF00);
        assertThat(decoded.argb()[2] >>> 24).isZero();
        assertThat(decoded.argb()[3]).isEqualTo(0xFFFFFFFF);
    }

    @Test
    void bytesThatAreNotAnImageAreRejectedWithAnExplanation() {
        assertThatThrownBy(() -> ImageCodec.decode("hello, I am not an image".getBytes(StandardCharsets.UTF_8), 0, 1000))
            .isInstanceOf(IOException.class)
            .hasMessageContaining("not an image format");
    }

    @Test
    void anImageWithTooManyPixelsIsRefusedBeforeItIsDecoded() throws Exception {
        byte[] big = png(100, 100, 0xFF123456);

        assertThatThrownBy(() -> ImageCodec.decode(big, 0, 9_999))
            .isInstanceOf(IOException.class)
            .hasMessageContaining("too large");
    }

    @Test
    void largeImagesAreDecodedAtReducedSize() throws Exception {
        byte[] big = png(1000, 500, 0xFF336699);

        ImageCodec.Pixels decoded = ImageCodec.decode(big, 250, 10_000_000);

        assertThat(decoded.width()).isLessThanOrEqualTo(500).isGreaterThan(100);
        assertThat((double) decoded.width() / decoded.height()).isBetween(1.9, 2.1);
        assertThat(decoded.argb()[0]).isEqualTo(0xFF336699);
    }

    @Test
    void smallImagesAreNotReduced() throws Exception {
        ImageCodec.Pixels decoded = ImageCodec.decode(png(40, 30, 0xFF000000), 2048, 10_000_000);

        assertThat(decoded.width()).isEqualTo(40);
        assertThat(decoded.height()).isEqualTo(30);
    }

    @Test
    void aTruncatedPngIsAnErrorNotACrash() throws Exception {
        byte[] whole = png(64, 64, 0xFF445566);
        byte[] cut = java.util.Arrays.copyOf(whole, whole.length / 2);

        assertThatThrownBy(() -> ImageCodec.decode(cut, 0, 10_000_000)).isInstanceOf(IOException.class);
    }
}
