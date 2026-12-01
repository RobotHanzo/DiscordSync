package dev.robothanzo.discordsync.forge1710;

import org.junit.jupiter.api.Test;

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
        String[] candidates = ItemIcons.itemCandidates("minecraft:diamond_sword", "diamond_sword", "item.swordDiamond");

        assertThat(candidates[0]).isEqualTo("minecraft:items/diamond_sword");
        assertThat(candidates).contains("minecraft:items/diamond_sword_standby", "minecraft:items/swordDiamond");
        assertThat(candidates).doesNotHaveDuplicates();
    }

    @Test
    void aModItemTriesWhatItWasBuiltWithThenItsRegistryNameInItsOwnDomain() {
        String[] candidates = ItemIcons.itemCandidates("examplemod:gem", "examplemod:gems/ruby", "item.exampleGem");

        assertThat(candidates[0]).isEqualTo("examplemod:items/gems/ruby");
        assertThat(candidates).containsSubsequence("examplemod:items/gems/ruby", "minecraft:items/gem",
            "examplemod:items/gem");
        assertThat(candidates).contains("examplemod:items/exampleGem");
    }

    @Test
    void aModItemWithNoIconNameStillGetsCandidatesFromItsRegistryName() {
        String[] candidates = ItemIcons.itemCandidates("examplemod:gem", null, null);

        assertThat(candidates).contains("minecraft:items/gem", "examplemod:items/gem");
    }
}
