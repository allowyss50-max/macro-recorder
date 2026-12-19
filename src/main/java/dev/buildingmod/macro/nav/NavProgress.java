package dev.buildingmod.macro.nav;

/**
 * Pure navigation bookkeeping (no Minecraft classes, unit tested): arrival check, stuck detection and the
 * path-calculation retry budget. Works in block coordinates and ticks.
 */
public final class NavProgress {
    public enum Result { RUNNING, ARRIVED, STUCK }

    /** Distance (blocks) the player must get closer to count as progress. */
    static final double PROGRESS_STEP = 1.0;

    private int tx, ty, tz;
    private double range;
    private long timeoutTicks;
    private int maxCalcRetries;

    private double bestDist;
    private long lastProgressTick;
    private int calcFailures;

    public void start(int tx, int ty, int tz, double range, long nowTick, long timeoutTicks, int maxCalcRetries) {
        this.tx = tx; this.ty = ty; this.tz = tz;
        this.range = Math.max(0, range);
        this.timeoutTicks = Math.max(1, timeoutTicks);
        this.maxCalcRetries = Math.max(0, maxCalcRetries);
        this.bestDist = Double.MAX_VALUE;
        this.lastProgressTick = nowTick;
        this.calcFailures = 0;
    }

    /** Straight-line distance between block positions. */
    public static double distance(int ax, int ay, int az, int bx, int by, int bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Same rule as Baritone's GoalNear: squared block distance <= range^2 (range 0 = exact block). */
    public boolean isArrived(int px, int py, int pz) {
        int dx = px - tx, dy = py - ty, dz = pz - tz;
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    public Result update(int px, int py, int pz, long nowTick) {
        if (isArrived(px, py, pz)) return Result.ARRIVED;
        double d = distance(px, py, pz, tx, ty, tz);
        if (d <= bestDist - PROGRESS_STEP || bestDist == Double.MAX_VALUE) {
            bestDist = d;
            lastProgressTick = nowTick;
        }
        return nowTick - lastProgressTick > timeoutTicks ? Result.STUCK : Result.RUNNING;
    }

    /** Resets the stuck timer, e.g. after the player was knocked back and the path is recalculated. */
    public void resetProgress(long nowTick) {
        bestDist = Double.MAX_VALUE;
        lastProgressTick = nowTick;
    }

    /** Records a failed path calculation. Returns true if another attempt is allowed. */
    public boolean onCalcFailed() {
        calcFailures++;
        return calcFailures <= maxCalcRetries;
    }

    public int calcFailures() { return calcFailures; }
    public long ticksSinceProgress(long nowTick) { return nowTick - lastProgressTick; }
    public String targetText() { return tx + " " + ty + " " + tz; }
}
