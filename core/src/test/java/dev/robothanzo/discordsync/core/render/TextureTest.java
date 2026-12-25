package dev.robothanzo.discordsync.core.render;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextureTest {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF000000;

    @Test
    void aMipmapIsTheGammaWeightedAverageOfItsTexels() {
        Texture checks = new Texture(2, 2, new int[] {WHITE, BLACK, BLACK, WHITE});

        assertThat(checks.sample(0.1, 0.1, 0)).isEqualTo(WHITE);
        assertThat(checks.sample(0.1, 0.1, 1)).isEqualTo(0xFFBABABA);
        // there is no level past the one texel, and a level between two is a blend of them
        assertThat(checks.sample(0.1, 0.1, 5)).isEqualTo(0xFFBABABA);
        assertThat(checks.sample(0.1, 0.1, 0.5)).isEqualTo(0xFFDDDDDD);
    }

    @Test
    void clearTexelsAddNoColourToAMipmap() {
        Texture half = new Texture(2, 2, new int[] {0xFF2040C0, 0, 0x00FF0000, 0xFF2040C0});

        assertThat(half.sample(0.9, 0.9, 1)).isEqualTo(0x7F2040C0);
    }
}
