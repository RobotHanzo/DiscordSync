package io.github.robothanzo.discordsync.core.testsupport;

import io.github.robothanzo.discordsync.core.config.ConfigOption;
import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** A mutable config holder for component tests that take a {@code Supplier<DiscordSyncConfig>}. */
public final class TestConfig implements Supplier<DiscordSyncConfig> {

    private final AtomicReference<DiscordSyncConfig> current =
        new AtomicReference<DiscordSyncConfig>(DiscordSyncConfig.defaults());

    @Override
    public DiscordSyncConfig get() {
        return current.get();
    }

    public <T> TestConfig set(ConfigOption<T> option, T value) {
        current.set(current.get().with(option, value));
        return this;
    }
}
