package dev.robothanzo.discordsync.core.render;

import dev.robothanzo.discordsync.core.testsupport.MemoryAssets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** The hook that lets a {@link TextureLibrary} draw a texture that no file of its pack provides. */
class TextureLibrarySynthesizerTest {

    private static final Texture DRAWN = new Texture(1, 1, new int[] {0xFF123456});

    @Test
    void isAskedOnlyForWhatNoFileProvidesAndOnlyOnce() {
        MemoryAssets assets = new MemoryAssets().texture("minecraft:items/apple", 16, 16, 0xFFAA0000);
        final List<String> asked = new CopyOnWriteArrayList<String>();
        TextureLibrary library = new TextureLibrary(assets, new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                asked.add(location);
                return Optional.of(DRAWN);
            }
        });

        assertThat(library.texture("minecraft:items/apple").get().pixel(0, 0)).as("the file").isEqualTo(0xFFAA0000);
        assertThat(library.texture("test:drawn").get()).isSameAs(DRAWN);
        assertThat(library.texture("test:drawn").get()).isSameAs(DRAWN);
        assertThat(library.has("test:drawn")).isTrue();

        assertThat(asked).containsExactly("test:drawn");
    }

    @Test
    void getsTheLibraryThatAskedSoItCanDrawFromTheTexturesOfThePack() {
        MemoryAssets assets = new MemoryAssets().texture("test:items/source", 16, 16, 0xFF00FF00);
        TextureLibrary library = new TextureLibrary(assets, new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                return asking.texture("test:items/source");
            }
        });

        assertThat(library.texture("test:made").get().pixel(0, 0)).isEqualTo(0xFF00FF00);
    }

    @Test
    void whatItCannotDrawIsAMissingTextureThatIsRemembered() {
        final int[] asked = {0};
        TextureLibrary library = new TextureLibrary(new MemoryAssets(), new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                asked[0]++;
                return Optional.empty();
            }
        });

        assertThat(library.texture("test:nothing")).isEmpty();
        assertThat(library.texture("test:nothing")).isEmpty();

        assertThat(asked[0]).isEqualTo(1);
    }

    @Test
    void aSynthesizerThatFailsIsAMissingTextureNotAnError() {
        TextureLibrary throwing = new TextureLibrary(new MemoryAssets(), new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                throw new IllegalStateException("broken");
            }
        });
        TextureLibrary returningNull = new TextureLibrary(new MemoryAssets(), new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                return null;
            }
        });

        assertThat(throwing.texture("test:x")).isEmpty();
        assertThat(returningNull.texture("test:x")).isEmpty();
    }

    @Test
    void isNotAskedForATileOfASheet() {
        final List<String> asked = new CopyOnWriteArrayList<String>();
        TextureLibrary library = new TextureLibrary(new MemoryAssets(), new TextureLibrary.Synthesizer() {
            @Override
            public Optional<Texture> synthesize(String location, TextureLibrary asking) {
                asked.add(location);
                return Optional.of(DRAWN);
            }
        });

        assertThat(library.texture("test:sheet", 2, 2, 1)).isEmpty();
        assertThat(asked).isEmpty();
    }

    @Test
    void aLibraryWithoutOneBehavesAsBefore() {
        assertThat(new TextureLibrary(new MemoryAssets()).texture("test:drawn")).isEmpty();
        assertThat(new TextureLibrary(new MemoryAssets(), null).texture("test:drawn")).isEmpty();
    }
}
