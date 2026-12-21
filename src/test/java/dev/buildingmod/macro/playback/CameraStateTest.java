package dev.buildingmod.macro.playback;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The camera during playback, measured per render frame like a player sees it: a game loop at a
 * given FPS runs ticks every 50 ms (START: replay sets the exact recorded angles, END: endTick) and
 * renders frames in between at their partial tick.
 */
class CameraStateTest {
    private static final double TICK = 0.05;

    /** One rendered frame: when, and the angles shown. */
    private record Shown(double time, float yaw, float pitch, boolean overridden) {}

    /**
     * Replays samples of yaw(t)/pitch(t) taken at every tick (like TickCapture does) for the given
     * seconds at the given FPS, through CameraState like the real game would. Real angles at tick k
     * are the recorded ones (the driver sets them exactly).
     */
    private static List<Shown> replay(DoubleUnaryOperator yaw, DoubleUnaryOperator pitch, double seconds, int fps,
                                      boolean useState) {
        int ticks = (int) Math.round(seconds / TICK);
        float[] fy = new float[ticks + 2], fp = new float[ticks + 2];
        for (int k = 0; k <= ticks + 1; k++) {
            fy[k] = (float) yaw.applyAsDouble(k * TICK);
            fp[k] = (float) pitch.applyAsDouble(k * TICK);
        }
        CameraState s = new CameraState();
        List<Shown> out = new ArrayList<>();
        double dt = 1.0 / fps;
        int tick = -1;
        float realYaw = 0, realPitch = 0;
        float[] v = new float[2];
        for (double time = 0; time < ticks * TICK; time += dt) {
            int due = (int) Math.floor(time / TICK + 1e-9);
            while (tick < due) { // run the ticks that are due before this frame (like Minecraft.runTick)
                tick++;
                realYaw = fy[tick];
                realPitch = fp[tick];
                if (useState) s.play(realYaw, realPitch, fy[tick + 1], fp[tick + 1], null);
                s.endTick(realYaw, realPitch);
            }
            float partial = (float) ((time - tick * TICK) / TICK);
            boolean ok = s.view(partial, v);
            out.add(ok ? new Shown(time, v[0], v[1], true) : new Shown(time, realYaw, realPitch, false));
        }
        return out;
    }

    /** Linear path through the per-tick samples: the best a 20-per-second recording can show. */
    private static double expected(DoubleUnaryOperator f, double time) {
        int k = (int) Math.floor(time / TICK + 1e-9);
        double a = f.applyAsDouble(k * TICK), b = f.applyAsDouble((k + 1) * TICK);
        return a + (b - a) * (time / TICK - k);
    }

    @Test
    void constantTurnMovesTheSameAmountEveryFrameAtAnyFps() {
        DoubleUnaryOperator yaw = t -> 100 + 90 * t;   // 90 degrees per second
        DoubleUnaryOperator pitch = t -> -20 + 30 * t; // 30 degrees per second
        for (int fps : new int[] {30, 60, 75, 144, 240}) {
            List<Shown> frames = replay(yaw, pitch, 2.0, fps, true);
            double want = 90.0 / fps, wantP = 30.0 / fps;
            for (int i = 1; i < frames.size(); i++) {
                Shown a = frames.get(i - 1), b = frames.get(i);
                assertTrue(b.overridden(), fps + " fps: frame " + i + " not driven");
                double dy = b.yaw() - a.yaw(), dp = b.pitch() - a.pitch();
                assertEquals(want, dy, want * 0.01 + 1e-3, fps + " fps: yaw step at frame " + i);
                assertEquals(wantP, dp, wantP * 0.01 + 1e-3, fps + " fps: pitch step at frame " + i);
            }
        }
    }

    @Test
    void oldPerTickSnappingIsWhatTheMetricCatches() {
        // Same measurement without the per-frame camera: most frames don't move, then one jumps.
        List<Shown> frames = replay(t -> 90 * t, t -> 0, 2.0, 144, false);
        int still = 0;
        double maxStep = 0;
        for (int i = 1; i < frames.size(); i++) {
            double d = frames.get(i).yaw() - frames.get(i - 1).yaw();
            if (d == 0) still++;
            maxStep = Math.max(maxStep, d);
        }
        assertTrue(still > frames.size() / 2, "snapping leaves most frames still");
        assertTrue(maxStep >= 4.4, "snapping jumps 4.5 degrees once a tick");
    }

    @Test
    void followsAnyRecordedMotionExactlyThroughTheSamples() {
        DoubleUnaryOperator yaw = t -> 40 * Math.sin(3 * t) + 200 * t;
        DoubleUnaryOperator pitch = t -> 25 * Math.cos(5 * t);
        for (int fps : new int[] {30, 60, 144, 240}) {
            for (Shown f : replay(yaw, pitch, 3.0, fps, true)) {
                assertEquals(expected(yaw, f.time()), f.yaw(), 2e-3, fps + " fps yaw at " + f.time());
                assertEquals(expected(pitch, f.time()), f.pitch(), 2e-3, fps + " fps pitch at " + f.time());
            }
        }
    }

    @Test
    void noLagAndNoStepAtTickBoundaries() {
        // The frame right at a tick shows exactly that tick's recorded angles (partial 0), and the
        // last frame before it is already almost there: no catch-up jump.
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.play(10, 5, 20, 7, null);
        s.endTick(10, 5);
        assertTrue(s.view(0f, v));
        assertEquals(10f, v[0], 1e-6);
        assertEquals(5f, v[1], 1e-6);
        assertTrue(s.view(0.99f, v));
        assertEquals(19.9f, v[0], 1e-4);
        s.play(20, 7, 30, 9, null);
        s.endTick(20, 7);
        assertTrue(s.view(0f, v));
        assertEquals(20f, v[0], 1e-6);
        assertEquals(7f, v[1], 1e-6);
    }

    @Test
    void yawIsNotWrappedSoATurnPast360StaysShort() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.play(350, 0, 370, 0, null);
        s.endTick(350, 0);
        s.view(0.5f, v);
        assertEquals(360f, v[0], 1e-4);
    }

    @Test
    void holdsWhenThereIsNoNextTick() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.play(30, 10, Float.NaN, Float.NaN, null);
        s.endTick(30, 10);
        for (float p = 0; p < 1; p += 0.1f) {
            assertTrue(s.view(p, v));
            assertEquals(30f, v[0], 1e-6);
            assertEquals(10f, v[1], 1e-6);
        }
    }

    @Test
    void stopsWhenReplayStopsOrSomethingElseTurnsThePlayer() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.play(0, 0, 10, 0, null);
        s.endTick(0, 0);
        assertTrue(s.view(0.5f, v));
        s.endTick(0, 0); // next tick: the replay did not re-arm (stopped, wait tick, executor moved on)
        assertFalse(s.view(0.5f, v));

        s.play(0, 0, 10, 0, null);
        s.endTick(45, 0); // another module (or the server) turned the player during the tick
        assertFalse(s.view(0.5f, v));

        s.play(0, 0, 10, 0, null);
        s.endTick(0, 0);
        s.off(); // paused / stopped
        assertFalse(s.view(0.5f, v));
    }

    @Test
    void usesSubTickSamplesWhenRecorded() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        // The mouse went to 30 at a quarter of the tick, then back to 20 at the next tick.
        s.play(0, 0, 20, 0, new float[] {0.25f, 30f, 4f, 0.5f, 25f, 2f});
        s.endTick(0, 0);
        s.view(0.125f, v);
        assertEquals(15f, v[0], 1e-4);
        assertEquals(2f, v[1], 1e-4);
        s.view(0.25f, v);
        assertEquals(30f, v[0], 1e-4);
        s.view(0.75f, v);
        assertEquals(22.5f, v[0], 1e-4);
        assertEquals(1f, v[1], 1e-4);
        // Bad samples (out of order, outside (0,1)) are skipped.
        s.play(0, 0, 10, 0, new float[] {0.5f, 5f, 0f, 0.4f, 99f, 0f, 1.2f, 99f, 0f});
        s.endTick(0, 0);
        s.view(0.45f, v);
        assertEquals(4.5f, v[0], 1e-4);
    }

    @Test
    void glideEasesToTheAimAndArrivesOnTime() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.glide(0, 0, 60, -30, 3);
        double last = -1;
        for (int tick = 0; tick < 3; tick++) {
            s.endTick(60, -30); // real angles are the aim, every tick
            for (float p = 0; p < 1; p += 1f / 8) {
                assertTrue(s.view(p, v), "gliding at tick " + tick);
                assertTrue(v[0] >= last - 1e-4, "never turns back");
                assertTrue(v[0] <= 60f + 1e-4 && v[1] >= -30f - 1e-4, "never overshoots");
                last = v[0];
            }
        }
        s.endTick(60, -30);
        assertFalse(s.view(0.1f, v), "done: the real angles show");
    }

    @Test
    void sameAimEveryTickDoesNotRestartTheGlide() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.glide(0, 0, 90, 0, 2);
        s.endTick(90, 0);
        s.view(0.9f, v);
        s.glide(90, 0, 90, 0, 2); // executor aims again at the same spot
        s.endTick(90, 0);
        s.view(0.9f, v);
        assertTrue(v[0] > 85f, "kept going: " + v[0]);
        s.glide(90, 0, 90, 0, 2);
        s.endTick(90, 0);
        assertFalse(s.view(0.5f, v), "arrived after 2 ticks");
    }

    @Test
    void glideTakesTheShortWayRoundAndStartsFromWhatIsOnScreen() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.glide(530, 0, -170, 0, 2); // 530 is 170: target -170 is 20 degrees further, not 700 back
        s.endTick(-170, 0);
        s.view(0.5f, v);
        assertTrue(v[0] > 530f && v[0] < 550f, "short way: " + v[0]);

        // Mid-glide retarget: starts from the angle on screen, not from the old real angle.
        s.glide(0, 0, 100, 0, 2);
        s.endTick(100, 0);
        s.view(0.5f, v);
        float onScreen = v[0];
        s.glide(100, 0, 0, 0, 2);
        s.endTick(0, 0);
        s.view(0f, v);
        assertEquals(onScreen, v[0], 1e-3);
    }

    @Test
    void glideStopsWhenThePlayerMovesTheMouse() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.glide(0, 0, 50, 0, 4);
        s.endTick(50, 0);
        assertTrue(s.view(0.5f, v));
        s.endTick(57, 3); // real angles changed by the mouse between ticks
        assertFalse(s.view(0.5f, v));
    }

    @Test
    void aClickNudgeDoesNotSnapTheCamera() {
        CameraState s = new CameraState();
        float[] v = new float[2];
        s.play(10, 5, 20, 7, null);
        s.acceptNudge(18, 9); // BlockAimHook turned the real aim for this tick's click
        s.endTick(18, 9);
        assertTrue(s.view(0.5f, v), "the view still follows the recording");
        assertEquals(15f, v[0], 1e-4f);
        assertEquals(6f, v[1], 1e-4f);

        s.acceptNudge(40, 0); // between ticks (not armed): ignored, a real turn still switches it off
        s.endTick(40, 0);
        assertFalse(s.view(0.5f, v));

        CameraState g = new CameraState();
        g.glide(0, 0, 90, 0, 3);
        g.acceptNudge(45, 0); // only replay ticks take nudges
        g.endTick(45, 0);
        assertFalse(g.view(0.5f, v));
    }
}
