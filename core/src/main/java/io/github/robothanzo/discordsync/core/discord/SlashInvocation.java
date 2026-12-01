package io.github.robothanzo.discordsync.core.discord;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/** A slash command run by a Discord user, with a way to answer it. */
public final class SlashInvocation {

    /** Answers the interaction. Discord requires a first response within three seconds. */
    public interface Responder {
        /** Acknowledges the command so a slower answer can follow; call before {@link #reply}. */
        void defer(boolean ephemeral);

        /** Sends the answer (or the answer after a {@link #defer}). Ephemeral replies are only visible to the invoker. */
        void reply(OutgoingMessage message, boolean ephemeral);
    }

    private final String name;
    private final Map<String, String> options;
    private final String userId;
    private final String userName;
    private final Set<String> roleIds;
    private final Responder responder;

    public SlashInvocation(String name, Map<String, String> options, String userId, String userName,
                           Set<String> roleIds, Responder responder) {
        this.name = name;
        this.options = Collections.unmodifiableMap(options);
        this.userId = userId;
        this.userName = userName;
        this.roleIds = Collections.unmodifiableSet(roleIds);
        this.responder = responder;
    }

    public String name() {
        return name;
    }

    /** Option values by name; user options hold the user's id. */
    public Map<String, String> options() {
        return options;
    }

    public String option(String optionName) {
        return options.get(optionName);
    }

    public String userId() {
        return userId;
    }

    public String userName() {
        return userName;
    }

    /** The invoker's role ids in the guild; empty in direct messages. */
    public Set<String> roleIds() {
        return roleIds;
    }

    public void defer(boolean ephemeral) {
        responder.defer(ephemeral);
    }

    public void reply(OutgoingMessage message, boolean ephemeral) {
        responder.reply(message, ephemeral);
    }

    public void reply(String text, boolean ephemeral) {
        responder.reply(OutgoingMessage.text(text), ephemeral);
    }
}
