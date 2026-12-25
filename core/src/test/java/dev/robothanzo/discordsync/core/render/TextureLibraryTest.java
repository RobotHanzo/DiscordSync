package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TextureLibraryTest {

    @Test
    void locationsMapToVanillasFolderLayout() {
        assertThat(TextureLibrary.pathOf("minecraft:items/apple"))
            .isEqualTo("assets/minecraft/textures/items/apple.png");
        assertThat(TextureLibrary.pathOf("thermalfoundation:items/material/gear"))
            .isEqualTo("assets/thermalfoundation/textures/items/material/gear.png");
        assertThat(TextureLibrary.pathOf("blocks/stone")).as("no domain means minecraft")
            .isEqualTo("assets/minecraft/textures/blocks/stone.png");
    }

    @Test
    void loadsAndCachesATexture() {
        MemoryAssets assets = new MemoryAssets().texture("minecraft:items/apple", 16, 16, 0xFFAA0000);
        TextureLibrary library = new TextureLibrary(assets);

        Texture first = library.texture("minecraft:items/apple").get();
        Texture second = library.texture("minecraft:items/apple").get();

        assertThat(first.width()).isEqualTo(16);
        assertThat(first.pixel(3, 3)).isEqualTo(0xFFAA0000);
        assertThat(second).isSameAs(first);
    }

    @Test
    void aMissingTextureIsEmptyAndRemembered() {
        TextureLibrary library = new TextureLibrary(new MemoryAssets());

        assertThat(library.texture("minecraft:items/nope")).isEmpty();
        assertThat(library.has("minecraft:items/nope")).isFalse();
    }

    @Test
    void anAnimationStripYieldsItsFirstFrame() {
        int[] strip = new int[16 * 48]; // three 16x16 frames: red, green, blue
        for (int i = 0; i < strip.length; i++) {
            int frame = i / (16 * 16);
            strip[i] = frame == 0 ? 0xFFFF0000 : (frame == 1 ? 0xFF00FF00 : 0xFF0000FF);
        }
        TextureLibrary library = new TextureLibrary(new MemoryAssets().pixels("minecraft:blocks/water_still", 16, 48, strip));

        Texture texture = library.texture("minecraft:blocks/water_still").get();

        assertThat(texture.width()).isEqualTo(16);
        assertThat(texture.height()).isEqualTo(16);
        assertThat(texture.pixel(5, 5)).isEqualTo(0xFFFF0000);
    }

    @Test
    void aTileUsesTheFullSheetEvenWhenItLooksLikeAnAnimationStrip() {
        String name = "railcraft:blocks/tank";
        int[] pixels = {0xFFFF0000, 0xFFFF0000, 0xFFFF0000, 0xFFFF0000,
            0xFF00FF00, 0xFF00FF00, 0xFF00FF00, 0xFF00FF00};
        TextureLibrary library = new TextureLibrary(new MemoryAssets().pixels(name, 2, 4, pixels));

        assertThat(library.texture(name).get().pixel(0, 0)).isEqualTo(0xFFFF0000);
        Texture second = library.texture(name, 1, 2, 1).get();
        assertThat(second.width()).isEqualTo(2);
        assertThat(second.height()).isEqualTo(2);
        assertThat(second.pixel(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(library.texture(name, 1, 2, 1)).containsSame(second);
        assertThat(library.texture(name, 1, 2, 2)).isEmpty();
    }

    @Test
    void aTileOfAnAnimatedSheetComesFromItsFirstFrame() {
        int[] strip = new int[4 * 8]; // two 4x4 frames; in the first, the bottom right quarter is green
        for (int i = 0; i < strip.length; i++) {
            strip[i] = i / 16 > 0 ? 0xFF0000FF : i % 4 >= 2 && i / 4 >= 2 ? 0xFF00FF00 : 0xFFFF0000;
        }
        TextureLibrary library = new TextureLibrary(new MemoryAssets().pixels("chisel:blocks/fan-v4", 4, 8, strip));

        Texture tile = library.texture("chisel:blocks/fan-v4", 2, 2, 3).get();

        assertThat(tile.width()).isEqualTo(2);
        assertThat(tile.height()).isEqualTo(2);
        assertThat(tile.pixel(0, 0)).isEqualTo(0xFF00FF00);
        assertThat(tile.pixel(1, 1)).isEqualTo(0xFF00FF00);
    }

    @Test
    void aFileThatIsNotAPngIsJustMissing() {
        MemoryAssets assets = new MemoryAssets().add("assets/minecraft/textures/items/broken.png", new byte[] {1, 2, 3});

        assertThat(new TextureLibrary(assets).texture("minecraft:items/broken")).isEmpty();
    }

    @Test
    void textureLookupClampsAndSamplesNearest() {
        int[] pixels = {0xFF000001, 0xFF000002, 0xFF000003, 0xFF000004};
        Texture t = new Texture(2, 2, pixels);

        assertThat(t.sample(0.0, 0.0)).isEqualTo(0xFF000001);
        assertThat(t.sample(0.99, 0.0)).isEqualTo(0xFF000002);
        assertThat(t.sample(0.0, 0.99)).isEqualTo(0xFF000003);
        assertThat(t.sample(1.0, 1.0)).as("clamped to the last pixel").isEqualTo(0xFF000004);
        assertThat(t.pixel(-5, -5)).isEqualTo(0xFF000001);
    }

    @Test
    void theFontNeedsTheAsciiSheet() {
        TextureLibrary without = new TextureLibrary(new MemoryAssets());

        assertThatThrownBy(without::font).isInstanceOf(IOException.class).hasMessageContaining("font/ascii.png");
    }

    @Test
    void theFontIsBuiltOnceFromThePack() throws Exception {
        TextureLibrary library = new TextureLibrary(new MemoryAssets().font());

        assertThat(library.font()).isSameAs(library.font());
    }
}
