package dev.buildingmod.macro.stats;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * X6: the numbers of one build (one F7 start, its fix passes and any "continue after a crash").
 * Plain fields so Gson can save it; no Minecraft classes, so it is tested in plain JUnit.
 */
public final class BuildStats {
    public enum Result {
        /** Still building (or the game closed before the end; see {@link #INTERRUPTED}). */
        RUNNING,
        FINISHED,
        STOPPED,
        /** Was RUNNING when the game closed or crashed. */
        INTERRUPTED
    }

    public String name = "";
    /** Epoch millis of the first start and of the end (0 while running). */
    public long startedAt;
    public long endedAt;
    /** Time spent building, and time spent paused (F10); not counted: time the game was closed. */
    public long activeMs;
    public long pausedMs;
    public int placed;
    public int broken;
    /** Of {@link #broken}: blocks removed by "clear the area first". */
    public int cleared;
    /** Block id (without state) -> how many the mod placed. */
    public Map<String, Integer> placedById = new LinkedHashMap<>();
    /** Money spent buying items on /shop during this build. */
    public double moneySpent;
    /** End-of-build check: blocks compared / wrong at first / made right / still wrong. checked = -1: no check ran. */
    public int checked = -1;
    public int wrong;
    public int fixed;
    public int stillWrong;
    /** How many times this build was continued after a crash or stop. */
    public int resumes;
    public Result result = Result.RUNNING;
    /** Why it stopped ("Stopped by you", "Low health"...), "" otherwise. */
    public String reason = "";

    public BuildStats() {}

    public static BuildStats start(String name, long now) {
        BuildStats s = new BuildStats();
        s.name = name == null || name.isBlank() ? "(no name)" : name;
        s.startedAt = now;
        return s;
    }

    public void addPlaced(String blockId) {
        placed++;
        String id = blockId == null ? "?" : blockId;
        int b = id.indexOf('[');
        if (b >= 0) id = id.substring(0, b);
        placedById.merge(id, 1, Integer::sum);
    }

    public void addBroken(boolean clearing) {
        broken++;
        if (clearing) cleared++;
    }

    /** Adds the time since the last tick; gaps over maxGapMs (game frozen, loading) count only maxGapMs. */
    public void addTime(long dtMs, boolean paused, long maxGapMs) {
        long dt = Math.max(0, Math.min(dtMs, maxGapMs));
        if (paused) pausedMs += dt;
        else activeMs += dt;
    }

    /** Blocks placed per minute of building time, 0 when under 5 seconds. */
    public double blocksPerMinute() {
        if (activeMs < 5_000) return 0;
        return placed * 60_000.0 / activeMs;
    }

    public boolean isRunning() {
        return result == Result.RUNNING;
    }

    /** Nothing happened worth keeping: no block placed or broken, no money spent, under 10 s. */
    public boolean isTrivial() {
        return placed == 0 && broken == 0 && moneySpent < 0.005 && activeMs < 10_000;
    }

    /** The block id placed most often, or "" if none. */
    public String topBlock() {
        String best = "";
        int n = 0;
        for (Map.Entry<String, Integer> e : placedById.entrySet()) {
            if (e.getValue() > n) {
                n = e.getValue();
                best = e.getKey();
            }
        }
        return best;
    }
}
