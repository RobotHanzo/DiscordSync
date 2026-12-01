package io.github.robothanzo.discordsync.core.link;

/** Human readable explanations of link outcomes, shared by the Discord and in-game commands. */
public final class LinkMessages {

    private LinkMessages() {
    }

    public static String describe(LinkResult result) {
        switch (result.status()) {
            case SUCCESS:
                return "Linked! Minecraft account " + result.account().name() + " is now connected to your Discord account.";
            case INVALID_CODE:
                return "That code is not valid. Codes can only be used once; ask for a new one.";
            case EXPIRED:
                return "That code has expired. Ask for a new one.";
            case MINECRAFT_ALREADY_LINKED:
                return "That Minecraft account is already linked to a Discord account. Unlink it first.";
            case DISCORD_ALREADY_LINKED:
                return "Your Discord account is already linked to a Minecraft account. Unlink it first.";
            case THROTTLED:
                return "Too many wrong codes. Wait a minute and try again.";
            default:
                return "The link could not be completed.";
        }
    }
}
