package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.forge.v1_7_10.item.ModNames;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ModNamesAndIconNamesTest {

    // ------------------------------------------------------------------ registry names

    @Test
    void aRegistryNameSplitsIntoNamespaceAndPath() {
        assertThat(ModNames.namespace("thermalfoundation:material")).isEqualTo("thermalfoundation");
        assertThat(ModNames.path("thermalfoundation:material")).isEqualTo("material");
        assertThat(ModNames.namespace("bare")).isEqualTo("minecraft");
        assertThat(ModNames.path("bare")).isEqualTo("bare");
    }

    @Test
    void vanillaItemsHaveNoModName() {
        assertThat(ModNames.displayName("minecraft:diamond_sword")).isEmpty();
        assertThat(ModNames.displayName("bare")).isEmpty();
    }

    @Test
    void aModThatIsNotLoadedFallsBackToItsId() {
        assertThat(ModNames.displayName("examplemod:gem")).isEqualTo("examplemod");
    }

    // ------------------------------------------------------------------ texture names

    @Test
    void aNameWithoutADomainIsVanilla() {
        assertThat(ItemIcons.qualify("items", "apple", "minecraft")).isEqualTo("minecraft:items/apple");
    }

    @Test
    void aNameWithADomainKeepsItAndGainsTheFolder() {
        assertThat(ItemIcons.qualify("items", "examplemod:tools/hammer", "minecraft"))
            .isEqualTo("examplemod:items/tools/hammer");
        assertThat(ItemIcons.qualify("blocks", "examplemod:machine", "minecraft")).isEqualTo("examplemod:blocks/machine");
    }

    @Test
    void aVanillaItemsCandidatesStartWithItsOwnTexture() {
        String[] candidates = ItemIcons.itemCandidates("minecraft:diamond_sword", "diamond_sword", "item.swordDiamond",
            null, Collections.<ModTextures.Root>emptyList());

        assertThat(candidates[0]).isEqualTo("minecraft:items/diamond_sword");
        assertThat(candidates).contains("minecraft:items/diamond_sword_standby", "minecraft:items/swordDiamond");
        assertThat(candidates).doesNotHaveDuplicates();
    }

    @Test
    void aModItemTriesWhatItWasBuiltWithThenItsRegistryNameInItsOwnDomain() {
        String[] candidates = ItemIcons.itemCandidates("examplemod:gem", "examplemod:gems/ruby", "item.exampleGem",
            null, Collections.<ModTextures.Root>emptyList());

        assertThat(candidates[0]).isEqualTo("examplemod:items/gems/ruby");
        assertThat(candidates).containsSubsequence("examplemod:items/gems/ruby", "minecraft:items/gem",
            "examplemod:items/gem");
        assertThat(candidates).contains("examplemod:items/exampleGem");
    }

    @Test
    void aModItemWithNoIconNameStillGetsCandidatesFromItsRegistryName() {
        String[] candidates = ItemIcons.itemCandidates("examplemod:gem", null, null, null,
            Collections.<ModTextures.Root>emptyList());

        assertThat(candidates).contains("minecraft:items/gem", "examplemod:items/gem");
    }

    // ------------------------------------------------------------------ the mod's own textures

    @TempDir
    Path dir;

    private File jar(String... entries) throws IOException {
        File file = dir.resolve("mod.jar").toFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            for (String entry : entries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(1);
                zip.closeEntry();
            }
        }
        return file;
    }

    private static List<ModTextures.Root> roots(ModTextures.Root root) {
        return Collections.singletonList(root);
    }

    @Test
    void aModIdWithCapitalsFindsItsLowerCaseTextureFolder() {
        String[] candidates = ItemIcons.itemCandidates("TexTest:noname", null, "item.noname", null,
            Collections.<ModTextures.Root>emptyList());

        assertThat(candidates).contains("textest:items/noname");
    }

    @Test
    void theModsOwnFilesDecideWhereTheTextureIs() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/tinker/textures/items/ingot_iron.png",
            "assets/tinker/textures/items/Hammer.png", "assets/tinker/textures/blocks/anvil_top.png",
            "assets/tinker/lang/en_US.lang"));

        String[] candidates = ItemIcons.itemCandidates("TConstruct:hammer", null, "item.hammer", null, roots(root));

        assertThat(candidates[0]).as("the real spelling of a file whose case differs").isEqualTo("tinker:items/Hammer");
    }

    @Test
    void aTextureInADifferentDomainThanTheModIdIsStillFound() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/unrelatedtex/textures/items/unrelated.png"));

        String[] candidates = ItemIcons.itemCandidates("TexTest:unrelated", null, "item.unrelated", null, roots(root));

        assertThat(candidates[0]).isEqualTo("unrelatedtex:items/unrelated");
    }

    @Test
    void anIconNameWithADomainIsLookedUpThere() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/thermalfoundation/textures/items/material/ingotCopper.png"));

        String[] candidates = ItemIcons.itemCandidates("ThermalFoundation:material", "thermalfoundation:material/ingotcopper",
            null, null, roots(root));

        assertThat(candidates[0]).isEqualTo("thermalfoundation:items/material/ingotCopper");
    }

    @Test
    void theStacksTranslationKeyCanIdentifyTheTextureOfASubtype() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/m/textures/items/ingredients.png",
            "assets/m/textures/items/ingredients/redLeaf.png", "assets/m/textures/items/ingredients/greenLeaf.png"));

        String[] candidates = ItemIcons.itemCandidates("m:ingredients", "m:ingredients", "item.m.ingredients",
            "item.m.ingredients.greenLeaf", roots(root));

        assertThat(candidates).startsWith("m:items/ingredients/greenLeaf", "m:items/ingredients");
        assertThat(candidates).doesNotContain("m:items/ingredients/redLeaf");
    }

    @Test
    void aConfiguredVariantCanUseTheGenericSpriteShippedByItsMod() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/m/textures/items/lootbag_generic.png"));

        String[] candidates = ItemIcons.itemCandidates("m:lootbag", null, "item.lootbag",
            "item.m.stone_age", roots(root));

        assertThat(candidates[0]).isEqualTo("m:items/lootbag_generic");
    }

    @Test
    void aFileFurtherDownIsUsedOnlyWhenItsNameIsUnique() throws IOException {
        ModTextures.Root root = ModTextures.scan(jar("assets/m/textures/items/tools/pickaxe.png",
            "assets/m/textures/items/tools/axe.png", "assets/m/textures/items/other/axe.png"));

        assertThat(root.find("items", "pickaxe", ModTextures.homes("m"))).containsExactly("m:items/tools/pickaxe");
        assertThat(root.find("items", "axe", ModTextures.homes("m"))).as("two files are called axe").isEmpty();
    }

    @Test
    void aTexturesFolderIsListedFromADirectoryToo() throws IOException {
        Path items = Files.createDirectories(dir.resolve("assets").resolve("mymod").resolve("textures").resolve("items"));
        Files.write(items.resolve("gem.png"), new byte[] {1});

        ModTextures.Root root = ModTextures.scan(dir.toFile());

        assertThat(root.find("items", "gem", ModTextures.homes("MyMod"))).containsExactly("mymod:items/gem");
    }

    @Test
    void aMissingOrUnreadableFileMeansNoTextures() {
        assertThat(ModTextures.scan(dir.resolve("nope.jar").toFile()).isEmpty()).isTrue();
        assertThat(ModTextures.of(null).isEmpty()).isTrue();
    }
}
