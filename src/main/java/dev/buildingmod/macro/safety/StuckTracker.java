package dev.buildingmod.macro.safety;

/**
 * Counts ticks in which nothing happens: the player has not moved, the executor's expected
 * position has not changed, and the player is not at that position. Pure logic.
 */
public final class StuckTracker {
    static final double MOVE_EPS = 0.15;
    static final double EXPECTED_EPS = 0.01;
    static final double ARRIVED = 0.6;

    private boolean have;
    private double ax, ay, az; // player anchor
    private double ex, ey, ez; // expected anchor
    private int ticks;

    public void reset() { have = false; ticks = 0; }

    /** @return ticks spent stuck so far. */
    public int update(double px, double py, double pz, double tx, double ty, double tz) {
        boolean expectedMoved = !have || dist(tx, ty, tz, ex, ey, ez) > EXPECTED_EPS;
        boolean playerMoved = !have || dist(px, py, pz, ax, ay, az) > MOVE_EPS;
        boolean arrived = dist(px, py, pz, tx, ty, tz) <= ARRIVED;
        if (expectedMoved || playerMoved || arrived) {
            have = true;
            ax = px; ay = py; az = pz;
            ex = tx; ey = ty; ez = tz;
            ticks = 0;
        } else {
            ticks++;
        }
        return ticks;
    }

    public int ticks() { return ticks; }

    static double dist(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x1 - x2, dy = y1 - y2, dz = z1 - z2;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
