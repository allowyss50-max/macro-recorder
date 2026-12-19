package dev.buildingmod.macro.homes;

import java.util.List;

/**
 * Pure decision logic for the route planner (no Minecraft classes, unit tested).
 *
 * Rules (from Alex):
 * - A home teleport is only used if a home lies within {@code maxHomeDistance} blocks (horizontal) of
 *   where the player is now, in the same dimension. That home is the "anchor" used to come back.
 * - The destination home is the home closest to the target (in the target's dimension).
 * - It is only used if teleporting there and walking the rest is shorter than walking the whole way.
 *   A teleport counts as {@link #TELEPORT_COST_BLOCKS} blocks of walking (menu, warmup, chunk loading).
 */
public final class RouteMath {
    /** Walking cost one teleport is worth: about 5 seconds of walking. */
    public static final double TELEPORT_COST_BLOCKS = 24;

    private RouteMath() {}

    public record Point(String dimension, int x, int y, int z) {}

    /** destination == null means: just walk. anchor = home near the start to teleport back with (may be null). */
    public record Decision(Home destination, Home anchor, double walkCost, double teleportCost) {
        public boolean usesTeleport() { return destination != null; }
    }

    public static double distance(int ax, int ay, int az, int bx, int by, int bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Nearest home in from's dimension within maxDist (horizontal), or null. */
    public static Home anchor(Point from, List<Home> homes, double maxDist) {
        Home best = null;
        double bestD = Double.MAX_VALUE;
        for (Home h : homes) {
            if (!Dimensions.same(h.dimension(), from.dimension())) continue;
            double d = h.horizontalDistanceTo(from.x(), from.z());
            if (d <= maxDist && d < bestD) {
                best = h;
                bestD = d;
            }
        }
        return best;
    }

    public static Decision decide(Point from, Point target, List<Home> homes, double maxDist) {
        boolean sameDim = Dimensions.same(from.dimension(), target.dimension());
        double walk = sameDim
                ? distance(from.x(), from.y(), from.z(), target.x(), target.y(), target.z())
                : Double.POSITIVE_INFINITY;
        Home anchor = anchor(from, homes, maxDist);
        if (anchor == null) return new Decision(null, null, walk, Double.POSITIVE_INFINITY);

        Home dest = null;
        double destCost = Double.POSITIVE_INFINITY;
        for (Home h : homes) {
            if (!Dimensions.same(h.dimension(), target.dimension())) continue;
            if (h.steps().isEmpty()) continue;
            double c = TELEPORT_COST_BLOCKS + distance(h.x(), h.y(), h.z(), target.x(), target.y(), target.z());
            if (c < destCost) {
                dest = h;
                destCost = c;
            }
        }
        if (dest == null || destCost >= walk) return new Decision(null, anchor, walk, destCost);
        return new Decision(dest, anchor, walk, destCost);
    }
}
