package dev.buildingmod.macro.exec;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OffPathTest {
    @Test
    void smallDriftIsLeftToTheDriftCorrection() {
        OffPath o = new OffPath();
        for (double e : new double[]{0, 0.3, 1.0, 2.4, OffPath.WALK_BACK}) assertEquals(OffPath.Verdict.ON_PATH, o.update(e));
    }

    @Test
    void aPushPastTheDriftCorrectionWalksBackAtOnce() {
        OffPath o = new OffPath();
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(OffPath.WALK_BACK + 0.1));
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(5.0));
        assertEquals(OffPath.Verdict.ON_PATH, o.update(0.5));
    }

    @Test
    void farAwayForAFewTicksStops() {
        OffPath o = new OffPath();
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(9));
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(9.5));
        assertEquals(OffPath.Verdict.TOO_FAR, o.update(10));
    }

    @Test
    void oneFarTickIsNotEnough() {
        OffPath o = new OffPath();
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(12));
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(12));
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(6)); // came back a bit: counter starts again
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(12));
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(12));
        assertEquals(OffPath.Verdict.TOO_FAR, o.update(12));
        o.reset();
        assertEquals(OffPath.Verdict.WALK_BACK, o.update(12));
        assertEquals(OffPath.Verdict.ON_PATH, o.update(Double.NaN));
    }
}
