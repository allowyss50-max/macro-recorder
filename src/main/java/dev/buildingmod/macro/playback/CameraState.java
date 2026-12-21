package dev.buildingmod.macro.playback;

/**
 * What the camera SHOWS between two ticks while the mod drives it. Pure logic, no Minecraft classes,
 * so it is unit-tested (CameraStateTest) at any frame rate.
 *
 * The player's real yRot/xRot (what movement, block targeting and the server use) are only ever set
 * at tick time by the caller and are exact. This class only answers "which angles should this render
 * frame show at partial tick p", which {@link CameraDriver} returns from the player's
 * getViewYRot/getViewXRot. Two kinds of motion:
 * <ul>
 *   <li>PLAY: replaying a recording. Path from this tick's recorded angles (p = 0) through the
 *       optional sub-tick samples to the next tick's angles (p = 1). Valid for one tick only: if the
 *       replay does not re-arm it on the next tick, the camera stops gliding.</li>
 *   <li>GLIDE: the mod aims somewhere (executor, combat, co-op). The real angles jump to the target at
 *       once (so the aim is exact), the view eases there from what was on screen over N ticks.</li>
 * </ul>
 * In both modes, if something else changes the real angles during a tick (the player moved the
 * mouse in a glide, the server turned the player, another module aimed), the override switches off
 * at the end of that tick and the camera shows the real angles again.
 */
public final class CameraState {
    private enum Mode { OFF, PLAY, GLIDE }

    private Mode mode = Mode.OFF;
    /** Path points: time (0..1 for PLAY, 0..1 of the glide for GLIDE), yaw, pitch. */
    private float[] pt = new float[0], py = new float[0], pp = new float[0];
    private int n;
    /** GLIDE length in ticks. */
    private float duration = 1f;
    /** Real angles the caller set; the override stays on only while the player still has them. */
    private float logicalYaw, logicalPitch;
    /** PLAY: armed during the current tick (cleared at its end). */
    private boolean armed;
    /** Override applies to render frames. */
    private boolean valid;
    /** GLIDE: END ticks since the glide started. */
    private int ticksDone;
    /** Ticks seen in total, to know whether the last shown angles are recent. */
    private long totalTicks;
    private float lastViewYaw = Float.NaN, lastViewPitch = Float.NaN;
    private long lastViewTick = -1;

    /**
     * Replay tick: the real angles were just set to (yaw, pitch). Next tick's angles may be NaN (end
     * of the recording or a wait tick next): then the view holds (or follows the samples, then holds).
     *
     * @param look sub-tick samples as triples (t, yaw, pitch), t strictly increasing in (0,1), angles
     *             already in the same frame as yaw/pitch (offset added); null or empty = none
     */
    public void play(float yaw, float pitch, float nextYaw, float nextPitch, float[] look) {
        int samples = look == null ? 0 : look.length / 3;
        boolean hasNext = !Float.isNaN(nextYaw) && !Float.isNaN(nextPitch);
        ensure(2 + samples);
        n = 0;
        add(0f, yaw, pitch);
        for (int i = 0; i < samples; i++) {
            float t = look[3 * i], sy = look[3 * i + 1], sp = look[3 * i + 2];
            if (!(t > pt[n - 1]) || t >= 1f || Float.isNaN(sy) || Float.isNaN(sp)) continue; // bad sample
            add(t, sy, sp);
        }
        if (hasNext) add(1f, nextYaw, nextPitch);
        mode = Mode.PLAY;
        logicalYaw = yaw;
        logicalPitch = pitch;
        armed = true;
        valid = false; // becomes valid at the end of this tick
    }

    /**
     * Aim: the real angles were just set to (toYaw, toPitch). The view eases there over {@code ticks}
     * ticks from what is on screen now (the last shown angles if a frame was drawn since the last
     * tick, else fromYaw/fromPitch, normally the player's angles before the aim).
     */
    public void glide(float fromYaw, float fromPitch, float toYaw, float toPitch, float ticks) {
        if (mode == Mode.GLIDE && Math.abs(wrap(toYaw - logicalYaw)) < 1e-3f
                && Math.abs(toPitch - logicalPitch) < 1e-3f) {
            logicalYaw = toYaw; // same aim again (callers aim every tick): keep the glide going
            return;
        }
        float sy = fromYaw, sp = fromPitch;
        if (lastViewTick == totalTicks && !Float.isNaN(lastViewYaw)) { // a frame was drawn since the last tick
            sy = lastViewYaw;
            sp = lastViewPitch;
        }
        logicalYaw = toYaw;
        logicalPitch = toPitch;
        if (!(ticks > 0f) || (Math.abs(wrap(toYaw - sy)) < 1e-3f && Math.abs(toPitch - sp) < 1e-3f)) {
            off(); // nothing to glide: show the real angles
            return;
        }
        ensure(2);
        n = 0;
        add(0f, sy, sp);
        // Shortest way round: the target may be written as -170 while the player is at 550.
        add(1f, sy + wrap(toYaw - sy), toPitch);
        duration = ticks;
        ticksDone = 0;
        mode = Mode.GLIDE;
        armed = false;
        valid = false; // becomes valid at the end of this tick
    }

    /**
     * PLAY tick: the caller turned the real angles a little for this tick only (BlockAimHook makes a
     * click land on the recorded block). Accept the new real angles so the override stays on and the
     * view keeps following the recorded path; without this the real angles would no longer match, the
     * override would switch off and the camera would jump to the nudged aim for one tick and back.
     * Does nothing outside a PLAY tick.
     */
    public void acceptNudge(float yaw, float pitch) {
        if (mode != Mode.PLAY || !armed) return;
        logicalYaw = yaw;
        logicalPitch = pitch;
    }

    /** Stop overriding (playback stopped or paused, wait tick). */
    public void off() {
        mode = Mode.OFF;
        valid = false;
        armed = false;
    }

    /** End of a client tick, with the player's real angles at that moment (NaN = no player). */
    public void endTick(float realYaw, float realPitch) {
        totalTicks++;
        if (Float.isNaN(realYaw) || Float.isNaN(realPitch)) {
            off();
            return;
        }
        boolean same = Math.abs(wrap(realYaw - logicalYaw)) < 1e-3f && Math.abs(realPitch - logicalPitch) < 1e-3f;
        switch (mode) {
            case PLAY -> {
                valid = armed && same;
                armed = false;
                if (!valid) mode = Mode.OFF;
            }
            case GLIDE -> {
                ticksDone++;
                valid = same && ticksDone - 1 < duration;
                if (!valid) mode = Mode.OFF;
            }
            case OFF -> valid = false;
        }
    }

    /**
     * Angles to show at this partial tick, written to out[0] = yaw, out[1] = pitch.
     * @return false when the view should show the player's real angles (nothing to override)
     */
    public boolean view(float partialTick, float[] out) {
        if (!valid) return false;
        float p = Float.isNaN(partialTick) ? 0f : Math.max(0f, Math.min(1f, partialTick));
        float u;
        if (mode == Mode.PLAY) {
            u = p;
        } else {
            float e = (ticksDone - 1) + p;
            float x = Math.max(0f, Math.min(1f, e / duration));
            u = x * (2f - x); // ease out: starts like a quick mouse move, settles softly
        }
        sample(u, out);
        lastViewYaw = out[0];
        lastViewPitch = out[1];
        lastViewTick = totalTicks;
        return true;
    }

    public boolean isActive() { return mode != Mode.OFF; }

    // ------------------------------------------------------------------ helpers

    private void sample(float u, float[] out) {
        if (n == 1 || u <= pt[0]) {
            out[0] = py[0];
            out[1] = pp[0];
            return;
        }
        for (int i = 1; i < n; i++) {
            if (u <= pt[i]) {
                float a = (u - pt[i - 1]) / (pt[i] - pt[i - 1]);
                out[0] = py[i - 1] + (py[i] - py[i - 1]) * a; // plain lerp: recorded yaw is continuous
                out[1] = pp[i - 1] + (pp[i] - pp[i - 1]) * a;
                return;
            }
        }
        out[0] = py[n - 1]; // after the last point (no next tick): hold
        out[1] = pp[n - 1];
    }

    private void ensure(int size) {
        if (pt.length < size) {
            pt = new float[size];
            py = new float[size];
            pp = new float[size];
        }
    }

    private void add(float t, float yaw, float pitch) {
        pt[n] = t;
        py[n] = yaw;
        pp[n] = pitch;
        n++;
    }

    /** Degrees wrapped to [-180, 180). */
    static float wrap(float d) {
        float r = d % 360f;
        if (r >= 180f) r -= 360f;
        if (r < -180f) r += 360f;
        return r;
    }
}
