package dev.buildingmod.macro.coop.plan;

import java.util.List;
import java.util.Map;

/**
 * Runtime collision rules: never work within 3 blocks of another member, never place where someone stands.
 * Ties are broken by member order (earlier = priority), so two members can never wait on each other forever.
 */
public final class Spacing {
    private Spacing() {}

    public static final int MIN_GAP = 3;

    /** Someone's feet or head block is the target. */
    public static boolean occupied(Pos target, Pos feet) {
        return feet != null && target.x() == feet.x() && target.z() == feet.z()
                && (target.y() == feet.y() || target.y() == feet.y() + 1);
    }

    /** Another member is in the same 3-block area as the target (Chebyshev distance < MIN_GAP). */
    public static boolean tooClose(Pos target, Pos other) {
        return other != null && Math.abs(target.x() - other.x()) < MIN_GAP
                && Math.abs(target.y() - other.y()) < MIN_GAP + 1 && Math.abs(target.z() - other.z()) < MIN_GAP;
    }

    /**
     * True if `self` may do a job at target now. Placing where anyone stands is always blocked; being near another
     * member only blocks the member that comes later in `members` (the earlier one goes first).
     */
    public static boolean clear(Job job, String self, List<String> members, Map<String, Pos> positions) {
        int myRank = members.indexOf(self);
        for (var e : positions.entrySet()) {
            String other = e.getKey();
            if (other.equals(self)) continue;
            Pos p = e.getValue();
            if (job.kind() == Job.Kind.PLACE && occupied(job.pos(), p)) return false;
            int rank = members.indexOf(other);
            boolean otherHasPriority = rank >= 0 && (myRank < 0 || rank < myRank);
            if (otherHasPriority && tooClose(job.pos(), p)) return false;
        }
        return true;
    }
}
