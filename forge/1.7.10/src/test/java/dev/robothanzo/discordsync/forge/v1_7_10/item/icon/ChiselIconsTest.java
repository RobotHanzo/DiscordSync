package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import com.cricketcraft.chisel.api.carving.CarvableHelper;
import dev.robothanzo.discordsync.core.item.IconSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChiselIconsTest {

    /** A block as Chisel's registration code sees one. */
    static class FakeBlock {
        final CarvableHelper carverHelper = new CarvableHelper();

        FakeBlock setHardness(float hardness) {
            return this;
        }
    }

    static class CarvableStairsMaker {
        final CarvableHelper carverHelper = new CarvableHelper();

        void create(String name, FakeBlock[] blocks) {
        }
    }

    /** Looks like Chisel's manager for its controllers, which names the picture that is really shown. */
    static class SubmapManagerFakeController {
        SubmapManagerFakeController(int meta, String texture) {
        }
    }

    /** Registration code of the shapes Chisel's has: a config switch, constants, and a loop over colour names. */
    static class Feature {
        static boolean enabled = true;
        static boolean oldTextures;
        static FakeBlock[] glasses = new FakeBlock[2];
        static FakeBlock[] stairs = new FakeBlock[2];

        void addBlocks() {
            if (enabled) {
                FakeBlock pillar = new FakeBlock().setHardness(2.0F);
                pillar.carverHelper.addVariation("tile.pillar.0.desc", 0, "pillar/column");
                pillar.carverHelper.addVariation("tile.pillar.1.desc", 1, "pillar/capstone", 5);
                pillar.carverHelper.addVariation("tile.pillar.2.desc", 2, "iron_block", "minecraft");
                pillar.carverHelper.registerAll(pillar, "pillar");
            }
            FakeBlock column = new FakeBlock();
            column.carverHelper.addVariation("tile.column.0.desc", 0, oldTextures ? "columnold/a" : "column/a");
            column.carverHelper.registerAll(column, "column");
            String[] colours = {"White", "Orange"};
            for (int i = 0; i < colours.length; i++) {
                String colour = colours[i].toLowerCase();
                Feature.glasses[i] = new FakeBlock();
                // Chisel copies the variations of a list to the block: what the list holds is not known
                for (FakeBlock copy : new ArrayList<FakeBlock>()) {
                    copy.setHardness(1.0F);
                }
                glasses[i].carverHelper.addVariation("tile.glass." + i + ".desc", i + 1, "glass/" + colour + "/plain");
                glasses[i].carverHelper.registerAll(glasses[i], "glass_" + colour);
            }
            CarvableStairsMaker maker = new CarvableStairsMaker();
            for (int i = 0; i < 4; i++) {
                maker.carverHelper.addVariation("tile.step." + i + ".desc", i, "step/" + i);
            }
            maker.create("step_stairs", Feature.stairs);
            FakeBlock futura = new FakeBlock();
            futura.carverHelper.addVariation("tile.futura.4.desc", 4, "futura/WIP/controller",
                new SubmapManagerFakeController(4, "futura/WIP/controllerPurple"));
            futura.carverHelper.registerAll(futura, "futura");
        }
    }

    private static byte[] classFile(Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    @Test
    void theTextureUnderAVariationIsDrawnFirstOnEveryFace() {
        IconSpec.Layer sign = IconSpec.Layer.of("chisel:blocks/warning/rad");

        IconSpec over = ChiselIcons.over(IconSpec.cube(sign, sign, sign), "water_still", 0x123456,
            Collections.<ModTextures.Root>emptyList());

        for (List<IconSpec.Layer> face : over.faces()) {
            assertThat(face).hasSize(2);
            assertThat(face.get(0).candidates()).containsExactly("minecraft:blocks/water_still");
            assertThat(face.get(0).tint()).isEqualTo(0x123456);
            assertThat(face.get(1)).isSameAs(sign);
        }
    }

    @Test
    void theTextureUnderAPaneIsDrawnInItsFlatPictureToo() {
        IconSpec.Layer sign = IconSpec.Layer.of("chisel:blocks/warning/rad");

        IconSpec over = ChiselIcons.over(IconSpec.sprite(sign), "water_still", -1,
            Collections.<ModTextures.Root>emptyList());

        assertThat(over.kind()).isEqualTo(IconSpec.Kind.SPRITE);
        assertThat(over.faces().get(0)).hasSize(2).last().isSameAs(sign);
        assertThat(ChiselIcons.over(IconSpec.none(), "water_still", -1, Collections.<ModTextures.Root>emptyList())
            .kind()).isEqualTo(IconSpec.Kind.NONE);
    }

    @Test
    void theTextureNamesAreReadFromTheRegistrationCodeWithoutRunningIt() throws IOException {
        Map<String, Map<Integer, ChiselRegistrations.Variation>> found = ChiselRegistrations.read(
            Collections.singletonList(classFile(Feature.class)), getClass().getClassLoader());

        assertThat(found).containsOnlyKeys("pillar", "column", "glass_white", "glass_orange", "step_stairs.0",
            "step_stairs.1", "futura");
        assertThat(found.get("futura").get(4).toString()).isEqualTo("chisel:futura/WIP/controllerPurple");
        assertThat(found.get("futura").get(4).quarter).isTrue();
        // a switch of the configuration is read, not guessed
        assertThat(found.get("column").get(0).toString()).isEqualTo("chisel:column/a");
        assertThat(found.get("step_stairs.1")).containsOnlyKeys(0, 8);
        assertThat(found.get("step_stairs.1").get(8).toString()).isEqualTo("chisel:step/3");
        assertThat(found.get("pillar")).containsOnlyKeys(0, 1, 2);
        assertThat(found.get("pillar").get(0).toString()).isEqualTo("chisel:pillar/column");
        assertThat(found.get("pillar").get(1).toString()).isEqualTo("chisel:pillar/capstone");
        assertThat(found.get("pillar").get(2).toString()).isEqualTo("minecraft:iron_block");
        assertThat(found.get("glass_orange").get(2).toString()).isEqualTo("chisel:glass/orange/plain");
        assertThat(Feature.enabled).isTrue();
        assertThat(Feature.glasses).containsOnlyNulls();
    }

    @Test
    void theFilesThatExistDecideWhichPictureAFaceShows(@TempDir Path dir) throws IOException {
        List<ModTextures.Root> textures = textures(dir, "a-top", "a-side", "b-ctmv", "b-top", "c-v9", "d", "d-ctm",
            "e-r4", "f");

        assertThat(faces(textures, "a")).contains("a-top").contains("a-side");
        assertThat(faces(textures, "b")).contains("b-top").contains("b-ctmv");
        assertThat(ChiselIcons.cube("chisel", "b", textures).faces().get(1).get(0).columns()).isEqualTo(2);
        assertThat(ChiselIcons.cube("chisel", "c", textures).faces().get(0).get(0).columns()).isEqualTo(3);
        assertThat(ChiselIcons.cube("chisel", "d", textures).faces().get(0).get(0).columns()).isEqualTo(1);
        assertThat(ChiselIcons.cube("chisel", "e", textures).faces().get(0).get(0).columns()).isEqualTo(2);
        assertThat(faces(textures, "f")).contains("chisel:blocks/f");
        assertThat(ChiselIcons.cube("chisel", "missing", textures)).isNull();
    }

    @Test
    void theColourUnderAGlowingBlockIsNotShaded() {
        IconSpec.Layer frame = IconSpec.Layer.of("chisel:blocks/hexPlating");
        IconSpec cube = ChiselIcons.over(IconSpec.cube(frame, frame, frame), "animations/glow", 0x804020,
            Collections.<ModTextures.Root>emptyList());

        IconSpec glowing = ChiselIcons.glowing(cube);

        assertThat(glowing.boxes()).singleElement()
            .satisfies(box -> assertThat(box.layers(IconSpec.Face.SOUTH)).containsExactly(frame));
        assertThat(glowing.quads()).hasSize(3).allSatisfy(quad -> {
            assertThat(quad.light()).isNull();
            assertThat(quad.layers()).singleElement().satisfies(layer -> assertThat(layer.tint()).isEqualTo(0x804020));
        });
    }

    @Test
    void thinKindsOfBlockAreDrawnThinOrFlat(@TempDir Path dir) throws IOException {
        IconSpec cube = ChiselIcons.cube("chisel", "f", textures(dir, "f"));

        assertThat(ChiselIcons.shaped("BlockCarvable", cube)).isSameAs(cube);
        assertThat(ChiselIcons.shaped("BlockCarvableSlab", cube).cubeHeight()).isEqualTo(0.5);
        assertThat(ChiselIcons.shaped("BlockCarvableCarpet", cube).cubeHeight()).isEqualTo(0.0625);
        assertThat(ChiselIcons.shaped("BlockCarvablePane", cube).kind()).isEqualTo(IconSpec.Kind.SPRITE);
    }

    private static String faces(List<ModTextures.Root> textures, String name) {
        return ChiselIcons.cube("chisel", name, textures).faces().toString();
    }

    private static List<ModTextures.Root> textures(Path dir, String... names) throws IOException {
        File blocks = new File(dir.toFile(), "assets/chisel/textures/blocks");
        Files.createDirectories(blocks.toPath());
        for (String name : names) {
            Files.write(new File(blocks, name + ".png").toPath(), new byte[0]);
        }
        return Collections.singletonList(ModTextures.scan(dir.toFile()));
    }
}
