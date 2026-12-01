package io.github.robothanzo.discordsync.core.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AvatarUrlsTest {

    private static final UUID PREMIUM = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    private static UUID offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void identifierIsTheUuidForRealAccounts() {
        assertThat(AvatarUrls.resolve("https://mc-heads.net/avatar/{identifier}/128", PREMIUM, "Notch"))
            .isEqualTo("https://mc-heads.net/avatar/069a79f4-44e9-4726-a5be-fca90e38aaf5/128");
    }

    @Test
    void identifierIsTheNameForOfflineModePlayers() {
        UUID uuid = offline("Steve");

        assertThat(AvatarUrls.isOfflineUuid(uuid)).isTrue();
        assertThat(AvatarUrls.resolve("https://x/{identifier}", uuid, "Steve")).isEqualTo("https://x/Steve");
    }

    @Test
    void realAccountsAreNeverMistakenForOfflineOnes() {
        assertThat(AvatarUrls.isOfflineUuid(PREMIUM)).isFalse();
        assertThat(AvatarUrls.isOfflineUuid(UUID.randomUUID())).isFalse();
    }

    @Test
    void allPlaceholdersAreSupported() {
        String url = AvatarUrls.resolve("{uuid}|{uuid-nodash}|{name}|{identifier}", PREMIUM, "Notch");

        assertThat(url).isEqualTo("069a79f4-44e9-4726-a5be-fca90e38aaf5|069a79f444e94726a5befca90e38aaf5|Notch|"
            + "069a79f4-44e9-4726-a5be-fca90e38aaf5");
    }

    @Test
    void namesAreUrlEncoded() {
        assertThat(AvatarUrls.resolve("https://x/{name}", offline("a b&c"), "a b&c")).isEqualTo("https://x/a+b%26c");
    }

    @Test
    void templatesWithoutPlaceholdersAreLeftAlone() {
        assertThat(AvatarUrls.resolve("https://example.com/steve.png", PREMIUM, "Notch"))
            .isEqualTo("https://example.com/steve.png");
    }
}
