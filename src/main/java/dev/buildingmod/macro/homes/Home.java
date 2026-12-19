package dev.buildingmod.macro.homes;

import java.util.List;

/**
 * A home Alex has on the server and showed the mod how to use.
 * x/y/z = the block the player stood on (feet) right after the teleport, in {@code dimension}
 * (e.g. "minecraft:overworld"). steps = what to press to get there. settleTicks = how long the
 * teleport took after the last step when it was recorded (server warmup + loading), plus margin.
 */
public record Home(String name, String dimension, int x, int y, int z, List<TeleportStep> steps,
                   int settleTicks, long createdAtMillis) {
    public Home {
        steps = List.copyOf(steps);
    }

    /** Horizontal distance from this home to a point (the 100-block rule ignores height). */
    public double horizontalDistanceTo(int px, int pz) {
        double dx = x - px, dz = z - pz;
        return Math.sqrt(dx * dx + dz * dz);
    }
}
