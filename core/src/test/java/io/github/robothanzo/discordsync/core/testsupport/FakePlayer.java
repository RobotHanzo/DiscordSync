package io.github.robothanzo.discordsync.core.testsupport;

import io.github.robothanzo.discordsync.core.platform.CommandSource;
import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McText;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** A player that doubles as a command source and records what it receives. */
public final class FakePlayer implements PlatformPlayer, CommandSource {

    private final String name;
    private final UUID uuid;
    public volatile int level;
    public volatile McText kickReason;
    public final List<McText> received = new CopyOnWriteArrayList<McText>();

    FakePlayer(String name, UUID uuid) {
        this.name = name;
        this.uuid = uuid;
    }

    public FakePlayer op(int permissionLevel) {
        this.level = permissionLevel;
        return this;
    }

    @Override
    public UUID uuid() {
        return uuid;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public int permissionLevel() {
        return level;
    }

    @Override
    public void sendMessage(McText message) {
        received.add(message);
    }

    @Override
    public void kick(McText reason) {
        this.kickReason = reason;
    }

    @Override
    public boolean isConsole() {
        return false;
    }

    @Override
    public Optional<PlatformPlayer> player() {
        return Optional.<PlatformPlayer>of(this);
    }

    public List<String> receivedTexts() {
        List<String> out = new ArrayList<String>();
        for (McText text : received) {
            out.add(text.toPlain());
        }
        return out;
    }

    public String receivedJoined() {
        StringBuilder sb = new StringBuilder();
        for (String line : receivedTexts()) {
            sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
