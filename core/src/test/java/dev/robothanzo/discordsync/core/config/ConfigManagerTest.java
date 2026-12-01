package dev.robothanzo.discordsync.core.config;

import dev.robothanzo.discordsync.core.testsupport.RecordingLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigManagerTest {

    @TempDir
    Path dir;

    private Path file;
    private RecordingLogger log;
    private ConfigManager manager;
    private final List<Set<ConfigOption<?>>> changes = new CopyOnWriteArrayList<Set<ConfigOption<?>>>();

    @BeforeEach
    void setUp() {
        file = dir.resolve("config").resolve("config.yml");
        log = new RecordingLogger();
        manager = newManager(Collections.<String, String>emptyMap());
    }

    @AfterEach
    void tearDown() {
        manager.stopWatching();
    }

    private ConfigManager newManager(Map<String, String> env) {
        ConfigManager m = new ConfigManager(file, "test", log, env);
        m.addListener(new ConfigManager.Listener() {
            @Override
            public void onConfigChanged(DiscordSyncConfig previous, DiscordSyncConfig current,
                                        Set<ConfigOption<?>> changed) {
                changes.add(changed);
            }
        });
        return m;
    }

    private String read() throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private void write(String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ loading

    @Test
    void firstLoadCreatesACommentedDefaultFile() throws IOException {
        ConfigManager.Result result = manager.load();

        assertThat(result.isOk()).isTrue();
        assertThat(file).exists();
        assertThat(read()).contains("discord:").contains("# The bot token");
        assertThat(manager.get().get(Options.TOKEN)).isEmpty();
        assertThat(log.infos).anyMatch(s -> s.contains("Created a default config"));
    }

    @Test
    void loadReadsExistingValues() throws IOException {
        Files.createDirectories(file.getParent());
        write("presence:\n  text: \"hi {online}\"\nchat:\n  max-length: 123\n");

        manager.load();

        assertThat(manager.get().get(Options.PRESENCE_TEXT)).isEqualTo("hi {online}");
        assertThat(manager.get().get(Options.MAX_LENGTH)).isEqualTo(123);
    }

    @Test
    void loadAddsNewOptionsToAnOldFileAndKeepsABackup() throws IOException {
        Files.createDirectories(file.getParent());
        write("presence:\n  text: \"mine\"\n");

        manager.load();

        assertThat(read()).contains("text: \"mine\"").contains("max-length:").contains("whitelist-mode:");
        assertThat(file.resolveSibling("config.yml.bak")).exists();
        assertThat(log.infos).anyMatch(s -> s.contains("new options"));
    }

    @Test
    void aBrokenFileOnStartupFallsBackToDefaultsInsteadOfCrashing() throws IOException {
        Files.createDirectories(file.getParent());
        write("general:\n  admin-op-level: 99\n");

        ConfigManager.Result result = manager.load();

        assertThat(result.isOk()).isFalse();
        assertThat(result.problems()).anyMatch(p -> p.contains("general.admin-op-level"));
        assertThat(manager.get().get(Options.ADMIN_OP_LEVEL)).isEqualTo(3);
        assertThat(read()).as("the user's file is left untouched").contains("admin-op-level: 99");
    }

    // ------------------------------------------------------------------ editing

    @Test
    void setValidatesSavesAndNotifies() throws Exception {
        manager.load();

        ConfigManager.Result result = manager.set(Options.PRESENCE_TEXT, "now {online}");

        assertThat(result.changed()).containsExactly(Options.PRESENCE_TEXT);
        assertThat(manager.get().get(Options.PRESENCE_TEXT)).isEqualTo("now {online}");
        assertThat(read()).contains("text: \"now {online}\"");
        assertThat(changes).hasSize(1);
        assertThat(changes.get(0)).containsExactly(Options.PRESENCE_TEXT);
    }

    @Test
    void settingTheSameValueChangesNothing() throws Exception {
        manager.load();

        ConfigManager.Result result = manager.set(Options.PRESENCE_ENABLED, "true");

        assertThat(result.changed()).isEmpty();
        assertThat(changes).isEmpty();
    }

    @Test
    void invalidInputIsRejectedWithoutTouchingTheFile() throws Exception {
        manager.load();
        String before = read();

        assertThatThrownBy(() -> manager.set(Options.ADMIN_OP_LEVEL, "17"))
            .isInstanceOf(ConfigException.class).hasMessageContaining("general.admin-op-level");

        assertThat(read()).isEqualTo(before);
        assertThat(manager.get().get(Options.ADMIN_OP_LEVEL)).isEqualTo(3);
        assertThat(changes).isEmpty();
    }

    @Test
    void editsSurviveAReloadFromDisk() throws Exception {
        manager.load();
        manager.set(Options.WHITELIST_MODE, "linked");
        manager.setValue(Options.ADMIN_ROLES, java.util.Arrays.asList("123456789012345678"));

        ConfigManager fresh = newManager(Collections.<String, String>emptyMap());
        fresh.load();

        assertThat(fresh.get().get(Options.WHITELIST_MODE)).isEqualTo(WhitelistMode.LINKED);
        assertThat(fresh.get().get(Options.ADMIN_ROLES)).containsExactly("123456789012345678");
    }

    // ------------------------------------------------------------------ reload

    @Test
    void reloadAppliesManualEditsAndReportsWhatChanged() throws Exception {
        manager.load();
        write("presence:\n  enabled: false\n"); // everything not mentioned keeps its default

        ConfigManager.Result result = manager.reload();

        assertThat(result.isOk()).isTrue();
        assertThat(result.changed()).containsExactly(Options.PRESENCE_ENABLED);
        assertThat(manager.get().get(Options.PRESENCE_ENABLED)).isFalse();
        assertThat(changes).hasSize(1);
    }

    @Test
    void aBrokenReloadKeepsTheLastGoodConfig() throws Exception {
        manager.load();
        manager.set(Options.PRESENCE_TEXT, "good");
        write("presence:\n  interval-seconds: 1\n");

        ConfigManager.Result result = manager.reload();

        assertThat(result.isOk()).isFalse();
        assertThat(manager.get().get(Options.PRESENCE_TEXT)).as("previous config stays active").isEqualTo("good");
        assertThat(log.errors).anyMatch(s -> s.contains("presence.interval-seconds"));
        assertThat(log.warnings).anyMatch(s -> s.contains("keeping the previous configuration"));
    }

    // ------------------------------------------------------------------ environment override

    @Test
    void environmentTokenOverridesTheFileButIsNeverWrittenToIt() throws Exception {
        Map<String, String> env = new HashMap<String, String>();
        env.put(ConfigManager.TOKEN_ENV, "secret-from-env");
        manager = newManager(env);

        manager.load();
        manager.set(Options.PRESENCE_TEXT, "edit triggers a save");

        assertThat(manager.get().get(Options.TOKEN)).isEqualTo("secret-from-env");
        assertThat(manager.get().isOverridden(Options.TOKEN)).isTrue();
        assertThat(read()).doesNotContain("secret-from-env");
        assertThat(manager.get().fileValue(Options.TOKEN)).isEmpty();
    }

    @Test
    void blankEnvironmentTokenIsIgnored() {
        Map<String, String> env = new HashMap<String, String>();
        env.put(ConfigManager.TOKEN_ENV, "   ");
        manager = newManager(env);

        manager.load();

        assertThat(manager.get().isOverridden(Options.TOKEN)).isFalse();
    }

    // ------------------------------------------------------------------ file watching

    @Test
    void editingTheFileOnDiskIsAppliedAutomatically() throws Exception {
        manager.load();
        manager.startWatching();

        write("chat:\n  max-length: 321\n");

        // The new config is visible a moment before the listeners are told about it, so wait for both.
        awaitUntil(() -> manager.get().get(Options.MAX_LENGTH) == 321 && !changes.isEmpty(), 15_000);
        assertThat(changes).isNotEmpty();
    }

    @Test
    void theManagersOwnWritesDoNotTriggerAReloadLoop() throws Exception {
        manager.load();
        manager.startWatching();

        manager.set(Options.MAX_LENGTH, "111");
        Thread.sleep(2500); // longer than the watcher's quiet period

        assertThat(changes).as("only the explicit set, no echo from the file watcher").hasSize(1);
        assertThat(log.infos).noneMatch(s -> s.contains("changed on disk"));
    }

    @Test
    void aBrokenEditOnDiskIsReportedOnceAndNotApplied() throws Exception {
        manager.load();
        manager.startWatching();

        write("presence:\n  interval-seconds: 1\n");

        awaitUntil(() -> !log.errors.isEmpty(), 15_000);
        Thread.sleep(1500);
        assertThat(manager.get().get(Options.PRESENCE_INTERVAL)).isEqualTo(30);
        assertThat(new ArrayList<String>(log.errors)).hasSize(1);
    }

    private static void awaitUntil(java.util.concurrent.Callable<Boolean> condition, long timeoutMillis) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.call()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("condition not met within " + timeoutMillis + "ms");
    }
}
