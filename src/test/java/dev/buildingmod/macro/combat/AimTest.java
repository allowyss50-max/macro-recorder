package dev.buildingmod.macro.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AimTest {
    static final float EPS = 0.01f;

    @Test
    void yawFollowsMinecraftConvention() {
        assertEquals(0f, Aim.wrap(Aim.yawTo(0, 0, 0, 5)), EPS);    // south (+Z)
        assertEquals(90f, Aim.wrap(Aim.yawTo(0, 0, -5, 0)), EPS);  // west (-X)
        assertEquals(-90f, Aim.wrap(Aim.yawTo(0, 0, 5, 0)), EPS);  // east (+X)
        assertEquals(-180f, Aim.wrap(Aim.yawTo(0, 0, 0, -5)), EPS); // north (-Z)
    }

    @Test
    void pitchIsPositiveLookingDown() {
        assertEquals(0f, Aim.pitchTo(10, 10, 3), EPS);
        assertEquals(45f, Aim.pitchTo(10, 7, 3), EPS);
        assertEquals(-45f, Aim.pitchTo(10, 13, 3), EPS);
    }

    @Test
    void wrapKeepsRange() {
        assertEquals(-170f, Aim.wrap(190f), EPS);
        assertEquals(170f, Aim.wrap(-190f), EPS);
        assertEquals(0f, Aim.wrap(720f), EPS);
    }

    @Test
    void approachTakesShortWayAndLimitsStep() {
        assertEquals(30f, Aim.approach(0f, 90f, 30f), EPS);
        assertEquals(90f, Aim.approach(80f, 90f, 30f), EPS);
        // 170 -> -170 is 20 degrees across the seam, not 340 the long way
        assertEquals(190f, Aim.approach(170f, -170f, 30f), EPS);
        assertEquals(-30f, Aim.approach(0f, -90f, 30f), EPS);
    }
}
