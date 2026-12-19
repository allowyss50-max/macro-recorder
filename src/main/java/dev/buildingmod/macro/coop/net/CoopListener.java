package dev.buildingmod.macro.coop.net;

/**
 * Membership events. Called on a co-op network thread, outside the node lock: hop to the client thread
 * before touching Minecraft, and never call the blocking {@link CoopNode#claim}/{@link CoopNode#tryLock} here.
 */
public interface CoopListener {
    default void memberJoined(String player) {}
    /** The member left, crashed or went silent; its claims and locks were already released. */
    default void memberLeft(String player) {}
    /** New leader's player name, or null when this instance is in no group (co-op off / not on a server). */
    default void leaderChanged(String leader) {}
}
