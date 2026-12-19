package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.action.MacroProgram;

import java.util.List;

/**
 * V8/V9. Multi-account co-op: up to 10 game instances on THIS PC, each logged in to one of Alex's
 * accounts, on the same server. They find each other over localhost only, elect a leader, share the
 * program and split the work. The executor asks before each action and reports when done.
 */
public interface Coop {
    boolean isActive();
    /** Player names of all connected instances including this one, leader first. */
    List<String> members();
    boolean isLeader();
    /** Leader: share program + placements with all members and start everyone. */
    void startShared(MacroProgram program);
    /** True if THIS instance should do action (segment, index) now; claims it atomically. */
    boolean claim(int segment, int index);
    /**
     * Same as {@link #claim} without ever making the game wait for the leader: TRUE do it, FALSE not now,
     * null = the answer is not in yet, ask again next tick. Game thread only.
     */
    default Boolean claimNow(int segment, int index) {
        return claim(segment, index);
    }
    void markDone(int segment, int index);
    /** True if another member already did (or holds a live claim on) this action. */
    boolean handledByOther(int segment, int index);
}
