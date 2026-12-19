package dev.buildingmod.macro.exec;

/** Pure math for looking at things (Minecraft convention: yaw 0 = +Z/south, pitch +90 = straight down). */
public final class Geometry {
    private Geometry() {}

    public static float yawTo(double dx, double dz) {
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    public static float pitchTo(double dx, double dy, double dz) {
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        return (float) -Math.toDegrees(Math.atan2(dy, horizontal));
    }

    /** Smallest signed difference a-b in degrees, in [-180, 180). */
    public static float wrapDegrees(float a) {
        float d = a % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    /** Moves `from` toward `to` by at most maxStep degrees (shortest way round). */
    public static float approach(float from, float to, float maxStep) {
        float d = wrapDegrees(to - from);
        if (Math.abs(d) <= maxStep) return from + d;
        return from + Math.signum(d) * maxStep;
    }
}
