package dev.buildingmod.macro.movement;

/**
 * Pure math for gentle drift correction (no Minecraft classes, unit-tested).
 *
 * During replay the recorded keys move the player; tiny differences (lag, a block pushed, starting a
 * few centimetres off) add up. Instead of teleporting (a visible snap, and servers rubber-band it)
 * we add a small extra push to the player's own analog move input, like tilting a controller stick a
 * little, so the player walks back onto the recorded line over a few ticks.
 *
 * Coordinates: Minecraft yaw 0 looks south (+z), 90 looks west (-x). Move input is (strafe, forward)
 * with strafe positive to the LEFT, exactly as Entity#getInputVector turns it into world motion:
 * worldX = strafe*cos - forward*sin, worldZ = forward*cos + strafe*sin.
 */
public final class Drift {
    /** Below this horizontal error (blocks) nothing is corrected: no jitter around the line. */
    public static final double DEADBAND = 0.02;
    /** Above this the player was clearly moved on purpose (knock-back, teleport): leave it to the executor. */
    public static final double GIVE_UP = 2.5;
    /** Fraction of the error removed per tick (gentle: ~10 ticks to close most of it). */
    public static final double GAIN = 0.25;
    /** Largest extra speed the correction asks for, blocks per tick (walking is ~0.216). */
    public static final double MAX_EXTRA_SPEED = 0.06;
    /** Steady speed for a full move input: walking on the ground, and flying in creative. */
    public static final double WALK_SPEED = 0.2158;
    public static final double FLY_SPEED = 0.545;

    private Drift() {}

    /**
     * World-space correction velocity (x, z) in blocks per tick toward the target, or {0, 0} inside the
     * dead band or past {@link #GIVE_UP}.
     */
    public static double[] correction(double px, double pz, double tx, double tz) {
        double ex = tx - px, ez = tz - pz;
        double d = Math.sqrt(ex * ex + ez * ez);
        if (d < DEADBAND || d > GIVE_UP || Double.isNaN(d)) return new double[]{0, 0};
        double speed = Math.min(MAX_EXTRA_SPEED, d * GAIN);
        return new double[]{ex / d * speed, ez / d * speed};
    }

    /** World velocity (x, z) -> move input (strafe, forward) for a player looking at yawDeg. */
    public static double[] worldToInput(double wx, double wz, float yawDeg) {
        double r = Math.toRadians(yawDeg);
        double s = Math.sin(r), c = Math.cos(r);
        return new double[]{wx * c + wz * s, -wx * s + wz * c};
    }

    /** Move input (strafe, forward) -> world direction (x, z); inverse of {@link #worldToInput}. */
    public static double[] inputToWorld(double strafe, double forward, float yawDeg) {
        double r = Math.toRadians(yawDeg);
        double s = Math.sin(r), c = Math.cos(r);
        return new double[]{strafe * c - forward * s, forward * c + strafe * s};
    }

    /**
     * The player's input plus the correction (already in input units), never longer than 1 so the
     * player can't go faster than a real player could.
     */
    public static double[] add(double strafe, double forward, double cs, double cf) {
        double x = strafe + cs, y = forward + cf;
        double len = Math.sqrt(x * x + y * y);
        if (len > 1.0) {
            x /= len;
            y /= len;
        }
        return new double[]{x, y};
    }

    /** Rotates a horizontal offset (x, z) by a yaw change in degrees (same sense as Minecraft yaw). */
    public static double[] rotate(double x, double z, double yawDeg) {
        double r = Math.toRadians(yawDeg);
        double s = Math.sin(r), c = Math.cos(r);
        return new double[]{x * c - z * s, x * s + z * c};
    }

    /** yaw difference snapped to the nearest quarter turn (placements only rotate by 90 degrees). */
    public static int quarterTurn(float actualYaw, float recordedYaw) {
        double diff = actualYaw - recordedYaw;
        diff = ((diff % 360) + 540) % 360 - 180; // -180..180
        return (int) (Math.round(diff / 90.0) * 90) % 360;
    }
}
