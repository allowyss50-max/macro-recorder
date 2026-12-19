package dev.buildingmod.macro.api;

/**
 * Camera of a recording at any moment inside a tick, from the sub-tick samples in {@link Frame#look()}.
 * No game state (unit-tested). The camera at partial tick {@code t} of frame {@code f} is found by
 * linear interpolation through the points (0, f.yaw/pitch), f's samples, (1, next.yaw/pitch). Without
 * samples this is the plain lerp from this tick's angles to the next tick's.
 */
public final class LookSamples {
    /** At most this many samples per tick are stored (enough for 400 fps; more are thinned out). */
    public static final int MAX_PER_TICK = 20;

    private LookSamples() {}

    /**
     * Yaw and pitch at partial tick {@code t} (0..1) of {@code f}. {@code next} is the frame of the
     * following tick (null = end / wait tick: the camera then holds the last sample).
     * Returns {yaw, pitch} without any placement yaw offset.
     */
    public static float[] at(Frame f, Frame next, float t) {
        float[] out = new float[2];
        at(f, next, t, out);
        return out;
    }

    /** Same as {@link #at(Frame, Frame, float)} into {@code out} (no allocation per render frame). */
    public static void at(Frame f, Frame next, float t, float[] out) {
        if (Float.isNaN(t)) t = 0f;
        t = Math.max(0f, Math.min(1f, t));
        float[] l = f.look();
        int n = l == null ? 0 : l.length / 3;
        float t0 = 0f, y0 = f.yaw(), p0 = f.pitch();
        for (int i = 0; i < n; i++) {
            float ti = l[3 * i], yi = l[3 * i + 1], pi = l[3 * i + 2];
            if (ti >= t) {
                lerp(t0, y0, p0, ti, yi, pi, t, out);
                return;
            }
            t0 = ti;
            y0 = yi;
            p0 = pi;
        }
        if (next == null) {
            out[0] = y0;
            out[1] = p0;
            return;
        }
        lerp(t0, y0, p0, 1f, next.yaw(), next.pitch(), t, out);
    }

    private static void lerp(float ta, float ya, float pa, float tb, float yb, float pb, float t, float[] out) {
        float span = tb - ta;
        float k = span <= 1e-6f ? 1f : (t - ta) / span;
        out[0] = ya + (yb - ya) * k;
        out[1] = pa + (pb - pa) * k;
    }

    /**
     * Turns raw samples of one tick into {@link Frame#look()}: {@code times} are nanoTime stamps,
     * {@code tickStart}/{@code tickEnd} the starts of this and the next tick. Keeps only samples where the
     * camera moved (plus the last still sample before a move, so a stop-then-turn keeps its shape),
     * drops samples outside (0,1), thins to {@link #MAX_PER_TICK}. Returns null when nothing is left.
     */
    public static float[] build(long[] times, float[] yaws, float[] pitches, int count, long tickStart, long tickEnd,
                                float startYaw, float startPitch) {
        if (count <= 0) return null;
        double len = Math.max(1, tickEnd - tickStart);
        float[] tmp = new float[count * 3];
        int m = 0;
        float lastY = startYaw, lastP = startPitch;
        boolean heldStill = false;
        float stillT = 0f;
        for (int i = 0; i < count; i++) {
            float t = (float) ((times[i] - tickStart) / len);
            if (!(t > 0f) || t >= 1f) continue;
            t = Math.round(t * 1000f) / 1000f;
            if (t <= 0f || t >= 1f) continue;
            float y = yaws[i], p = pitches[i];
            if (y == lastY && p == lastP) {
                heldStill = true;
                stillT = t;
                continue;
            }
            if (heldStill && (m == 0 || stillT > tmp[m - 3])) {
                tmp[m++] = stillT;
                tmp[m++] = lastY;
                tmp[m++] = lastP;
            }
            heldStill = false;
            if (m > 0 && t <= tmp[m - 3]) { // same rounded time: keep the newest angles
                tmp[m - 2] = y;
                tmp[m - 1] = p;
            } else {
                tmp[m++] = t;
                tmp[m++] = y;
                tmp[m++] = p;
            }
            lastY = y;
            lastP = p;
        }
        int samples = m / 3;
        if (samples == 0) return null;
        if (samples <= MAX_PER_TICK) {
            float[] out = new float[m];
            System.arraycopy(tmp, 0, out, 0, m);
            return out;
        }
        // Thin out evenly, always keeping the last sample (where the camera ended up in this tick).
        float[] out = new float[MAX_PER_TICK * 3];
        for (int k = 0; k < MAX_PER_TICK; k++) {
            int src = (int) Math.round((double) (k + 1) * samples / MAX_PER_TICK) - 1;
            System.arraycopy(tmp, src * 3, out, k * 3, 3);
        }
        return out;
    }
}
