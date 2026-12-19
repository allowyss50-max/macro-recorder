package dev.buildingmod.macro.coop.net;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Pure claim/lock state, mirrored on every member; the leader's copy decides. Not thread-safe
 * (CoopNode guards it). Keys: {@code a:<seg>:<idx>} for program actions (cleared by a new run),
 * {@code l:<name>} for generic locks (kept across runs).
 */
final class ClaimTable {
    enum State { CLAIMED, DONE }

    record Entry(String key, String holder, State state) {}

    private final Map<String, Entry> entries = new HashMap<>();
    private String runId = "";

    static String actionKey(int segment, int index) {
        return "a:" + segment + ":" + index;
    }

    static String lockKey(String name) {
        return "l:" + name;
    }

    static boolean isAction(String key) {
        return key.startsWith("a:");
    }

    String runId() {
        return runId;
    }

    /** Switches to a new run (forgets all action claims/done marks). Same id = no-op. */
    boolean beginRun(String id) {
        if (id == null) id = "";
        if (id.equals(runId)) return false;
        runId = id;
        entries.keySet().removeIf(ClaimTable::isAction);
        return true;
    }

    /**
     * Leader decision. Granted when nobody holds the key, the caller already holds it, or the holder is no
     * longer alive. Never granted for an action already done.
     */
    boolean tryClaim(String key, String who, Predicate<String> alive) {
        Entry e = entries.get(key);
        if (e != null) {
            if (e.state == State.DONE) return false;
            if (!e.holder.equals(who) && alive.test(e.holder)) return false;
        }
        entries.put(key, new Entry(key, who, State.CLAIMED));
        return true;
    }

    void markClaimed(String key, String holder) {
        Entry e = entries.get(key);
        if (e != null && e.state == State.DONE) return;
        entries.put(key, new Entry(key, holder, State.CLAIMED));
    }

    void markDone(String key, String by) {
        entries.put(key, new Entry(key, by, State.DONE));
    }

    /** Releases only if {@code holder} still holds a live (not done) claim on key. */
    boolean release(String key, String holder) {
        Entry e = entries.get(key);
        if (e == null || e.state != State.CLAIMED || !e.holder.equals(holder)) return false;
        entries.remove(key);
        return true;
    }

    /** Drops every open claim and lock of a member that left. Done marks stay. */
    int releaseAll(String holder) {
        int before = entries.size();
        entries.values().removeIf(e -> e.state == State.CLAIMED && e.holder.equals(holder));
        return before - entries.size();
    }

    /** Done by anyone, or claimed by someone else who is still alive. */
    boolean handledByOther(String key, String self, Predicate<String> alive) {
        Entry e = entries.get(key);
        if (e == null) return false;
        if (e.state == State.DONE) return true;
        return !e.holder.equals(self) && alive.test(e.holder);
    }

    boolean isDone(String key) {
        Entry e = entries.get(key);
        return e != null && e.state == State.DONE;
    }

    /** Holder of a live claim, or null. */
    String holder(String key, Predicate<String> alive) {
        Entry e = entries.get(key);
        if (e == null || e.state != State.CLAIMED) return null;
        return alive.test(e.holder) ? e.holder : null;
    }

    List<Entry> snapshot() {
        return new ArrayList<>(entries.values());
    }

    /** Replaces everything with the leader's state. */
    void load(String run, List<Entry> list) {
        runId = run == null ? "" : run;
        entries.clear();
        for (Entry e : list) entries.put(e.key, e);
    }

    int size() {
        return entries.size();
    }
}
