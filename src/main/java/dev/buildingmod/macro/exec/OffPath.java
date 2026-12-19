package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.movement.Drift;

/**
 * Timeline mode: is the player still where the recording was? Pure logic, unit-tested.
 *
 * Up to {@link #WALK_BACK} blocks (horizontal) the movement module's drift correction steers the
 * player back while the frames go on. Further away (water, a mob, a piston, a falling block moved
 * the player) replaying more frames would place and break blocks in the wrong spots, so the frames
 * wait and the executor walks back first. Further than {@link #TOO_FAR} for a few ticks in a row,
 * the run stops and says why (same distance as the safety monitor uses in the step plan).
 */
final class OffPath {
    /** Above this the drift correction gives up and the executor walks back. */
    static final double WALK_BACK = Drift.GIVE_UP;
    /** Above this (for {@link #TOO_FAR_TICKS} ticks) the run stops: pushed far away. */
    static final double TOO_FAR = ActionExecutor.SAFETY_TOLERANCE;
    static final int TOO_FAR_TICKS = 3;

    enum Verdict { ON_PATH, WALK_BACK, TOO_FAR }

    private int farTicks;

    void reset() {
        farTicks = 0;
    }

    /** @param error horizontal distance (blocks) from the player to where the recording was this tick */
    Verdict update(double error) {
        if (Double.isNaN(error)) {
            farTicks = 0;
            return Verdict.ON_PATH;
        }
        if (error > TOO_FAR) {
            if (++farTicks >= TOO_FAR_TICKS) return Verdict.TOO_FAR;
        } else {
            farTicks = 0;
        }
        return error > WALK_BACK ? Verdict.WALK_BACK : Verdict.ON_PATH;
    }
}
