package dev.buildingmod.macro.combat;

/** Pure look-angle math in Minecraft's convention (yaw 0 = +Z/south, 90 = -X/west; pitch +down). */
public final class Aim {
    private Aim() {}

    /** Yaw in degrees to look from (fromX, fromZ) toward (toX, toZ). */
    public static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    /** Pitch in degrees to look from an eye at fromY to a point at toY, horizontally `horizontal` away. */
    public static float pitchTo(double fromY, double toY, double horizontal) {
        return (float) -Math.toDegrees(Math.atan2(toY - fromY, horizontal));
    }

    /** Wraps an angle into [-180, 180). */
    public static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    /** Moves `current` toward `target` by at most `maxStep` degrees, taking the short way round. */
    public static float approach(float current, float target, float maxStep) {
        float diff = wrap(target - current);
        if (Math.abs(diff) <= maxStep) return current + diff;
        return current + Math.signum(diff) * maxStep;
    }
}
