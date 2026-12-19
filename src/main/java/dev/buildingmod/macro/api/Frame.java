package dev.buildingmod.macro.api;

/**
 * One game tick of recorded input. down/clicks are parallel to {@link Recording#keyIds()}.
 * down[i]    = key i held at the start of the tick (KeyMapping.isDown()).
 * clicks[i]  = KeyMapping.clickCount at the start of the tick (presses not yet consumed).
 * hotbarSlot = selected hotbar slot 0-8 (so mouse-wheel changes replay too).
 *
 * Full-detail fields (all optional; old recordings and frames built with the 5-argument constructor
 * have none of them):
 * look  = camera between this tick and the next, sampled every rendered frame while it moved:
 *         triples (t, yaw, pitch), t = fraction 0..1 of the time from this tick's start to the next
 *         tick's start, strictly increasing. null/empty = the camera did not move inside the tick.
 *         Use {@link LookSamples#at} to get the camera for any partial tick.
 * pos   = player feet x, y, z at the start of the tick (null = unknown).
 * flags = player state at the start of the tick: {@link #FLYING} | {@link #SPRINTING} |
 *         {@link #SNEAKING} | {@link #ON_GROUND} | {@link #CREATIVE}; -1 = unknown.
 */
public record Frame(float yaw, float pitch, int hotbarSlot, boolean[] down, int[] clicks,
                    float[] look, double[] pos, int flags) {
    public static final int FLYING = 1;
    public static final int SPRINTING = 2;
    public static final int SNEAKING = 4;
    public static final int ON_GROUND = 8;
    /** Game mode was creative (creative inventory available, instant break). */
    public static final int CREATIVE = 16;
    /** flags value when the state is not known (old recordings, synthetic frames). */
    public static final int UNKNOWN = -1;

    public Frame(float yaw, float pitch, int hotbarSlot, boolean[] down, int[] clicks) {
        this(yaw, pitch, hotbarSlot, down, clicks, null, null, UNKNOWN);
    }

    /** Number of sub-tick camera samples. */
    public int lookCount() { return look == null ? 0 : look.length / 3; }

    public boolean hasPos() { return pos != null && pos.length == 3; }

    public boolean hasFlags() { return flags >= 0; }

    /** True when the state is known and has {@code bit} set. */
    public boolean is(int bit) { return flags >= 0 && (flags & bit) != 0; }

    /** Same frame with the camera changed (look samples, if any, are shifted by the same amounts). */
    public Frame withCamera(float newYaw, float newPitch) {
        float dy = newYaw - yaw, dp = newPitch - pitch;
        float[] l = null;
        if (look != null) {
            l = look.clone();
            for (int i = 0; i + 2 < l.length; i += 3) {
                l[i + 1] += dy;
                l[i + 2] += dp;
            }
        }
        return new Frame(newYaw, newPitch, hotbarSlot, down, clicks, l, pos, flags);
    }

    /** Same frame with the sub-tick camera samples replaced. */
    public Frame withLook(float[] newLook) {
        return new Frame(yaw, pitch, hotbarSlot, down, clicks, newLook, pos, flags);
    }
}
