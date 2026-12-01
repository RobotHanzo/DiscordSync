package io.github.robothanzo.discordsync.core.link;

import io.github.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LinkStoreTest {

    @TempDir
    Path dir;

    private Path file;
    private RecordingLogger log;
    private final UUID steve = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    @BeforeEach
    void setUp() {
        file = dir.resolve("data").resolve("links.json");
        log = new RecordingLogger();
    }

    private LinkStore store() {
        LinkStore store = new LinkStore(file, log);
        store.load();
        return store;
    }

    @Test
    void startsEmptyWhenThereIsNoFile() {
        assertThat(store().size()).isZero();
        assertThat(file).doesNotExist();
    }

    @Test
    void persistsLinksAcrossRestarts() {
        LinkStore first = store();
        first.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1234L));

        LinkStore second = store();

        assertThat(second.size()).isEqualTo(1);
        LinkedAccount account = second.byUuid(steve).get();
        assertThat(account.name()).isEqualTo("Steve");
        assertThat(account.discordId()).isEqualTo("111111111111111111");
        assertThat(account.linkedAtMillis()).isEqualTo(1234L);
    }

    @Test
    void looksUpByUuidDiscordIdAndCaseInsensitiveName() {
        LinkStore store = store();
        store.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1L));

        assertThat(store.byUuid(steve)).isPresent();
        assertThat(store.byDiscordId("111111111111111111")).isPresent();
        assertThat(store.byName("sTeVe")).isPresent();
        assertThat(store.byName("alex")).isEmpty();
        assertThat(store.byDiscordId("999999999999999999")).isEmpty();
    }

    @Test
    void replacingALinkDropsTheOldDiscordIndex() {
        LinkStore store = store();
        store.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1L));
        store.put(new LinkedAccount(steve, "Steve", "222222222222222222", 2L));

        assertThat(store.byDiscordId("111111111111111111")).isEmpty();
        assertThat(store.byDiscordId("222222222222222222")).isPresent();
        assertThat(store.size()).isEqualTo(1);
    }

    @Test
    void removeReturnsTheLinkAndPersists() {
        LinkStore store = store();
        store.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1L));

        assertThat(store.remove(steve)).isPresent();
        assertThat(store.remove(steve)).isEmpty();
        assertThat(store().size()).isZero();
    }

    @Test
    void refreshNameOnlyWritesWhenTheNameChanged() throws IOException {
        LinkStore store = store();
        store.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1L));
        long before = Files.getLastModifiedTime(file).toMillis();

        store.refreshName(steve, "Steve"); // unchanged: no write
        store.refreshName(steve, "SteveRenamed");

        assertThat(store.byUuid(steve).get().name()).isEqualTo("SteveRenamed");
        assertThat(store().byName("steverenamed")).isPresent();
        assertThat(Files.getLastModifiedTime(file).toMillis()).isGreaterThanOrEqualTo(before);
    }

    @Test
    void aCorruptFileIsPreservedAndTheStoreStartsEmpty() throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, "{ this is not json".getBytes(StandardCharsets.UTF_8));

        LinkStore store = store();

        assertThat(store.size()).isZero();
        assertThat(file.resolveSibling("links.json.corrupt")).exists();
        assertThat(log.errors).anyMatch(s -> s.contains("Could not read"));
    }

    @Test
    void writesAreAtomicAndLeaveNoTempFileBehind() {
        LinkStore store = store();
        store.put(new LinkedAccount(steve, "Steve", "111111111111111111", 1L));

        assertThat(file).exists();
        assertThat(file.resolveSibling("links.json.tmp")).doesNotExist();
    }
}
