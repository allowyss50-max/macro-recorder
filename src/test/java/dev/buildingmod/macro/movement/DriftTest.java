package dev.buildingmod.macro.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DriftTest {
    private static final double E = 1e-9;

    @Test
    void noCorrectionInsideDeadbandOrWhenFarAway() {
        assertArrayEquals(new double[]{0, 0}, Drift.correction(0, 0, 0.01, 0.01), E);
        assertArrayEquals(new double[]{0, 0}, Drift.correction(0, 0, 3, 0), E);
    }

    @Test
    void correctionPointsAtTargetAndIsGentle() {
        double[] c = Drift.correction(0, 0, 0.1, 0);
        assertEquals(0.1 * Drift.GAIN, c[0], E);
        assertEquals(0, c[1], E);
        double[] big = Drift.correction(0, 0, 0, -2);
        assertEquals(0, big[0], E);
        assertEquals(-Drift.MAX_EXTRA_SPEED, big[1], E); // capped: never a snap
    }

    @Test
    void inputMatchesMinecraftMovement() {
        // yaw 0 = south (+z): forward input goes +z, strafe (left) goes +x... looking south, left is east (+x).
        assertArrayEquals(new double[]{0, 1}, Drift.inputToWorld(0, 1, 0f), E);
        assertArrayEquals(new double[]{1, 0}, Drift.inputToWorld(1, 0, 0f), E);
        // yaw 90 = west (-x): forward goes -x.
        assertArrayEquals(new double[]{-1, 0}, Drift.inputToWorld(0, 1, 90f), 1e-6);
        for (float yaw : new float[]{0f, 37f, 90f, -135f, 400f}) {
            double[] in = Drift.worldToInput(0.3, -0.7, yaw);
            assertArrayEquals(new double[]{0.3, -0.7}, Drift.inputToWorld(in[0], in[1], yaw), 1e-9);
        }
    }

    @Test
    void addedInputNeverLongerThanOne() {
        double[] v = Drift.add(0, 1, 0.2, 0.2);
        assertEquals(1.0, Math.hypot(v[0], v[1]), 1e-9);
        assertArrayEquals(new double[]{0.1, 0.2}, Drift.add(0, 0, 0.1, 0.2), E);
    }

    @Test
    void rotationFollowsYaw() {
        // A step south (+z) seen after the camera turned 90 degrees (now looking west) is a step west (-x).
        assertArrayEquals(new double[]{-1, 0}, Drift.rotate(0, 1, 90), 1e-9);
        assertArrayEquals(new double[]{0, -1}, Drift.rotate(0, 1, 180), 1e-9);
    }

    @Test
    void quarterTurnSnaps() {
        assertEquals(0, Drift.quarterTurn(10f, 9.5f));
        assertEquals(90, Drift.quarterTurn(100f, 10f));
        assertEquals(-90, Drift.quarterTurn(-80f, 10f));
        assertEquals(0, Drift.quarterTurn(370f, 10f));
        assertEquals(180, Math.abs(Drift.quarterTurn(190f, 10f)));
    }
}
