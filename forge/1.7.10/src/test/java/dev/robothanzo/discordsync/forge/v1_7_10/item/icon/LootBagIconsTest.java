package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LootBagIconsTest {

    private static final String CONFIG = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        + "<LootGroups>\n"
        + "  <LootGroup GroupMetaID=\"0\" GroupName=\"trash\" Rarity=\"0\">\n"
        + "    <Loot Identifier=\"a\" ItemName=\"minecraft:string\" Amount=\"1\"/>\n"
        + "  </LootGroup>\n"
        + "  <LootGroup GroupMetaID=\"1\" GroupName=\"stone\" LootbagIcon=\"enhancedlootbags:stone_age\"></LootGroup>\n"
        + "  <LootGroup GroupMetaID=\"38\" GroupName=\"ae\" LootbagIcon=\"enhancedlootbags:ae2\"></LootGroup>\n"
        + "  <LootGroup GroupMetaID=\"40\" GroupName=\"bare\" LootbagIcon=\"seeds\"></LootGroup>\n"
        + "  <LootGroup GroupMetaID=\"41\" GroupName=\"blank\" LootbagIcon=\" \"></LootGroup>\n"
        + "</LootGroups>\n";

    @TempDir
    Path dir;

    private Path config(String xml) throws IOException {
        Path file = dir.resolve("LootBags.xml");
        Files.write(file, xml.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static List<String> candidates(IconSpec icon) {
        assertThat(icon.kind()).isEqualTo(IconSpec.Kind.SPRITE);
        return icon.faces().get(0).get(0).candidates();
    }

    @Test
    void aGroupsBagIsThePictureItsConfigNamesWithThePlainBagBehindIt() throws IOException {
        Path file = config(CONFIG);

        assertThat(candidates(LootBagIcons.resolve(38, file)))
            .containsExactly("enhancedlootbags:items/ae2", "enhancedlootbags:items/lootbag_generic");
        assertThat(candidates(LootBagIcons.resolve(1, file)).get(0)).isEqualTo("enhancedlootbags:items/stone_age");
    }

    @Test
    void aPictureNameWithoutADomainBelongsToTheLootBagMod() throws IOException {
        assertThat(candidates(LootBagIcons.resolve(40, config(CONFIG))).get(0)).isEqualTo("enhancedlootbags:items/seeds");
    }

    @Test
    void aGroupWithoutAPictureOfItsOwnIsThePlainBag() throws IOException {
        Path file = config(CONFIG);

        assertThat(candidates(LootBagIcons.resolve(0, file))).containsExactly("enhancedlootbags:items/lootbag_generic");
        assertThat(candidates(LootBagIcons.resolve(41, file))).as("a blank name").containsExactly(
            "enhancedlootbags:items/lootbag_generic");
        assertThat(candidates(LootBagIcons.resolve(99, file))).as("a group that does not exist").containsExactly(
            "enhancedlootbags:items/lootbag_generic");
    }

    @Test
    void aMissingOrBrokenConfigGivesThePlainBag() throws IOException {
        assertThat(candidates(LootBagIcons.resolve(38, dir.resolve("nope.xml")))).containsExactly(
            "enhancedlootbags:items/lootbag_generic");
        assertThat(candidates(LootBagIcons.resolve(38, config("<LootGroups><LootGroup GroupMetaID=\"38\" LootbagIcon=\"x\""))))
            .containsExactly("enhancedlootbags:items/lootbag_generic");
    }

    @Test
    void aConfigThatChangedIsReadAgain() throws IOException {
        Path file = config(CONFIG);
        assertThat(candidates(LootBagIcons.resolve(38, file)).get(0)).isEqualTo("enhancedlootbags:items/ae2");

        Files.write(file, CONFIG.replace("ae2", "ae9").getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + 5000));

        assertThat(candidates(LootBagIcons.resolve(38, file)).get(0)).isEqualTo("enhancedlootbags:items/ae9");
    }

    @Test
    void theItemIsRecognisedByItsRegistryNameInAnyCase() {
        assertThat(LootBagIcons.is("enhancedlootbags:lootbag")).isTrue();
        assertThat(LootBagIcons.is("EnhancedLootBags:lootbag")).isTrue();
        assertThat(LootBagIcons.is("thaumcraft:ItemLootBag")).isFalse();
    }
}
