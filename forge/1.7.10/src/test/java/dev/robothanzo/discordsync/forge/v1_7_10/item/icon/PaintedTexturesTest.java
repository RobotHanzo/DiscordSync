package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.assets.AssetSource;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PaintedTexturesTest {

    private static final String SWORDS = "assets/tinker/textures/items/longsword/";

    private final Map<String, byte[]> files = new HashMap<String, byte[]>();
    private final PaintedTextures textures = new PaintedTextures(new AssetSource() {
        @Override
        public Optional<byte[]> read(String path) {
            return Optional.ofNullable(files.get(path));
        }
    }, PaintedTexturesTest.class.getClassLoader());

    private static byte[] png(int argb) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private int pixel(String path) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(textures.read(path).get())).getRGB(0, 0);
    }

    @Test
    void theClassMadeFromAPainterCanBeListedWhereThereAreNoClientClasses() throws IOException {
        final byte[] code = PaintedTextures.build(
            node("com/arc/bloodarsenal/common/tinkers/TextureResourcePackBloodInfusedIron"),
            node("com/arc/bloodarsenal/common/tinkers/TextureResourcePackBase"));

        Class<?> built = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("net.minecraft.client.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }

            Class<?> define() {
                return defineClass(null, code, 0, code.length);
            }
        }.define();

        assertThat(built.getDeclaredFields()).extracting("name").contains("name").doesNotContain("delegate");
    }

    private ClassNode node(String name) throws IOException {
        ClassNode node = new ClassNode();
        new ClassReader(getClass().getClassLoader().getResourceAsStream(name + ".class")).accept(node, 0);
        return node;
    }

    @Test
    void theModsOwnMethodPaintsTheBlankPart() throws IOException {
        files.put(SWORDS + "_longsword_blade.png", png(0xFF306090));

        assertThat(pixel(SWORDS + "bloodinfusediron_longsword_blade.png")).isEqualTo(0xFF600000);
    }

    @Test
    void theIronPartIsPaintedWhereThereIsNoBlankOne() throws IOException {
        files.put(SWORDS + "iron_longsword_blade.png", png(0xFF202020));

        assertThat(pixel(SWORDS + "bloodinfusediron_longsword_blade.png")).isEqualTo(0xFF200000);
    }

    @Test
    void aPictureTheClientWouldHaveLoadedIsHandedToThePainter() throws IOException {
        files.put(SWORDS + "_longsword_blade.png", png(0xFF000000));
        files.put("assets/avaritia/textures/items/ticoninfinity.png", png(0xFF12AB34));

        assertThat(pixel(SWORDS + "avaritia_infinitymetal_longsword_blade.png")).isEqualTo(0xFF12AB34);
    }

    @Test
    void aFileThatExistsIsLeftAsItIs() throws IOException {
        files.put(SWORDS + "_longsword_blade.png", png(0xFF306090));
        files.put(SWORDS + "bloodinfusediron_longsword_blade.png", png(0xFF00FF00));

        assertThat(pixel(SWORDS + "bloodinfusediron_longsword_blade.png")).isEqualTo(0xFF00FF00);
    }

    @Test
    void nothingIsMadeUpForAnotherMaterialOrAModThatIsNotInstalled() throws IOException {
        files.put(SWORDS + "_longsword_blade.png", png(0xFF306090));

        assertThat(textures.read(SWORDS + "iron_longsword_blade.png")).isEmpty();
        assertThat(textures.read(SWORDS + "bedrockium_longsword_blade.png")).isEmpty();
        assertThat(PaintedTextures.paints("bloodinfusediron", PaintedTexturesTest.class.getClassLoader())).isTrue();
        assertThat(PaintedTextures.paints("bedrockium", PaintedTexturesTest.class.getClassLoader())).isFalse();
    }
}
