package dev.buildingmod.macro.coop.plan;

/**
 * Travel/work estimates in ticks, using the same movement constants as Baritone's ActionCosts
 * (walk 4.317 m/s, sprint 5.612 m/s, a 1-block jump ~ walking 1 block extra, falls cheap, pillaring = jump + place).
 * Only used to balance and order work, so rough is fine; what matters is that climbing costs more than walking.
 */
public final class CostModel {
    private CostModel() {}

    public static final double WALK_ONE_BLOCK = 20 / 4.317;   // 4.633
    public static final double SPRINT_ONE_BLOCK = 20 / 5.612; // 3.564
    public static final double JUMP_ONE_BLOCK = 2.5;
    public static final double FALL_ONE_BLOCK = 1.5;
    public static final double PLACE_TICKS = 5;
    public static final double BREAK_TICKS = 20;
    public static final double USE_TICKS = 4;
    /** Reach: a job within this distance needs no walking. */
    public static final double REACH = 4.0;

    /** Estimated ticks to get within reach of `to` starting at `from` (Baritone-like costs). */
    public static double travel(Pos from, Pos to) {
        if (from == null || to == null) return 0;
        double dx = to.x() - from.x(), dz = to.z() - from.z();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        int dy = to.y() - from.y();
        double flat = Math.max(0, horiz - REACH);
        double vertical = 0;
        if (dy > 2) vertical = (dy - 2) * (WALK_ONE_BLOCK + JUMP_ONE_BLOCK + PLACE_TICKS); // pillar/stairs up
        else if (dy < -3) vertical = (-dy - 3) * FALL_ONE_BLOCK;
        // Long flat trips are sprinted, short ones walked.
        double perBlock = flat > 8 ? SPRINT_ONE_BLOCK : WALK_ONE_BLOCK;
        return flat * perBlock + vertical;
    }

    public static double work(Job j) {
        return switch (j.kind()) {
            case PLACE -> PLACE_TICKS;
            case BREAK -> BREAK_TICKS;
            case USE -> USE_TICKS;
        };
    }

    /** Ticks to do a queue in order from a start position. */
    public static double queueTicks(Pos start, java.util.List<Job> queue) {
        double t = 0;
        Pos at = start;
        for (Job j : queue) {
            t += travel(at, j.pos()) + work(j);
            at = j.pos();
        }
        return t;
    }
}
