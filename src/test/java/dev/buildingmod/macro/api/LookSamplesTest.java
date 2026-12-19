package dev.buildingmod.macro.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LookSamplesTest {
    static Frame f(float yaw, float pitch, float... look) {
        return new Frame(yaw, pitch, 0, new boolean[0], new int[0], look.length == 0 ? null : look, null, Frame.UNKNOWN);
    }

    @Test
    void noSamplesIsPlainLerpToNextTick() {
        float[] o = LookSamples.at(f(0, 10), f(20, 30), 0.25f);
        assertEquals(5f, o[0], 1e-5);
        assertEquals(15f, o[1], 1e-5);
    }

    @Test
    void samplesAreFollowed() {
        // fast turn early in the tick, then still
        Frame a = f(0, 0, 0.2f, 30f, 0f, 0.4f, 40f, 0f);
        Frame b = f(40, 0);
        assertEquals(15f, LookSamples.at(a, b, 0.1f)[0], 1e-4);
        assertEquals(30f, LookSamples.at(a, b, 0.2f)[0], 1e-4);
        assertEquals(35f, LookSamples.at(a, b, 0.3f)[0], 1e-4);
        assertEquals(40f, LookSamples.at(a, b, 0.9f)[0], 1e-4);
        assertEquals(0f, LookSamples.at(a, b, 0f)[0], 1e-4);
        assertEquals(40f, LookSamples.at(a, b, 1f)[0], 1e-4);
    }

    @Test
    void endHoldsLastSample() {
        Frame a = f(0, 0, 0.5f, 10f, 5f);
        float[] o = LookSamples.at(a, null, 0.9f);
        assertEquals(10f, o[0], 1e-5);
        assertEquals(5f, o[1], 1e-5);
        o = LookSamples.at(f(3, 4), null, 0.7f);
        assertEquals(3f, o[0], 1e-5);
    }

    @Test
    void buildKeepsOnlyMovesAndTheStopBeforeATurn() {
        long s = 1_000_000_000L, e = s + 50_000_000L;
        long[] t = {s + 5_000_000, s + 10_000_000, s + 15_000_000, s + 20_000_000, s + 25_000_000, s + 30_000_000};
        float[] y = {0f, 0f, 5f, 5f, 5f, 9f};
        float[] p = {1f, 1f, 1f, 1f, 1f, 1f};
        float[] l = LookSamples.build(t, y, p, t.length, s, e, 0f, 1f);
        assertNotNull(l);
        // 0.3 (moved to 5), 0.5 (still at 5 just before the turn), 0.6 (moved to 9); the still 0.1/0.2 at start
        // keep the frame's own angle and are kept only as the "still before move" point 0.2
        assertArrayEquals(new float[]{0.2f, 0f, 1f, 0.3f, 5f, 1f, 0.5f, 5f, 1f, 0.6f, 9f, 1f}, l, 1e-6f);
    }

    @Test
    void buildReturnsNullWhenCameraStill() {
        long s = 0, e = 50_000_000L;
        assertNull(LookSamples.build(new long[]{10_000_000}, new float[]{3f}, new float[]{4f}, 1, s, e, 3f, 4f));
        assertNull(LookSamples.build(new long[0], new float[0], new float[0], 0, s, e, 3f, 4f));
    }

    @Test
    void buildThinsHighFps() {
        int n = 200;
        long s = 0, e = 50_000_000L;
        long[] t = new long[n];
        float[] y = new float[n], p = new float[n];
        for (int i = 0; i < n; i++) {
            t[i] = (long) ((i + 1) * (e / (double) (n + 1)));
            y[i] = i + 1;
        }
        float[] l = LookSamples.build(t, y, p, n, s, e, 0f, 0f);
        assertEquals(LookSamples.MAX_PER_TICK * 3, l.length);
        assertEquals(200f, l[l.length - 2], 1e-6f); // last sample kept
        for (int i = 3; i < l.length; i += 3) assertTrue(l[i] > l[i - 3]);
    }

    @Test
    void withCameraShiftsSamples() {
        Frame a = f(10, 0, 0.5f, 20f, 3f);
        Frame b = a.withCamera(100, 1);
        assertEquals(110f, b.look()[1], 1e-5);
        assertEquals(4f, b.look()[2], 1e-5);
        assertEquals(20f, a.look()[1], 1e-5); // original untouched
    }

    @Test
    void oldConstructorHasNoDetail() {
        Frame a = new Frame(1, 2, 3, new boolean[1], new int[1]);
        assertEquals(0, a.lookCount());
        assertFalse(a.hasPos());
        assertFalse(a.hasFlags());
        assertFalse(a.is(Frame.SNEAKING));
    }
}
