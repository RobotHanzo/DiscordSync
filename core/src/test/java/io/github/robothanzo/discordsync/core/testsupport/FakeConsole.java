package io.github.robothanzo.discordsync.core.testsupport;

import io.github.robothanzo.discordsync.core.platform.CommandSource;
import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McText;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** The server console as a command source. */
public final class FakeConsole implements CommandSource {

    public final List<McText> received = new CopyOnWriteArrayList<McText>();

    @Override
    public String name() {
        return "Server";
    }

    @Override
    public boolean isConsole() {
        return true;
    }

    @Override
    public Optional<PlatformPlayer> player() {
        return Optional.empty();
    }

    @Override
    public int permissionLevel() {
        return 4;
    }

    @Override
    public void sendMessage(McText message) {
        received.add(message);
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
