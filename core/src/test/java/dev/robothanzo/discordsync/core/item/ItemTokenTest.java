package dev.robothanzo.discordsync.core.item;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ItemTokenTest {

    @Test
    void findsTheTokenIgnoringCase() {
        assertThat(ItemToken.contains("look at my [ITEM]!", "[item]")).isTrue();
        assertThat(ItemToken.contains("look at my item", "[item]")).isFalse();
    }

    @Test
    void anEmptyTokenNeverMatches() {
        assertThat(ItemToken.contains("anything", "")).isFalse();
        assertThat(ItemToken.replace("anything", "", "x")).isEqualTo("anything");
        assertThat(ItemToken.split("anything", "")).containsExactly("anything");
    }

    @Test
    void theTokenIsMatchedLiterallyNotAsARegex() {
        assertThat(ItemToken.contains("a.b", ".")).isTrue();
        assertThat(ItemToken.contains("abc", ".")).isFalse();
        assertThat(ItemToken.replace("1+1 and 1+1", "1+1", "two")).isEqualTo("two and two");
    }

    @Test
    void replacementTextIsLiteralToo() {
        assertThat(ItemToken.replace("[item]", "[item]", "$1 \\ [Odd $ Name]")).isEqualTo("$1 \\ [Odd $ Name]");
    }

    @Test
    void replacesEveryOccurrence() {
        assertThat(ItemToken.replace("[item] and [Item]", "[item]", "[Sword]")).isEqualTo("[Sword] and [Sword]");
    }

    @Test
    void splitGivesOnePieceMoreThanThereAreTokens() {
        assertThat(ItemToken.split("a [item] b [item]", "[item]")).containsExactly("a ", " b ", "");
        assertThat(ItemToken.split("[item]", "[item]")).containsExactly("", "");
        assertThat(ItemToken.split("no token", "[item]")).containsExactly("no token");
    }
}
