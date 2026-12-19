package dev.buildingmod.macro.nav;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NavProgressTest {
    private static NavProgress started(double range, long timeout) {
        NavProgress p = new NavProgress();
        p.start(10, 64, 10, range, 0, timeout, 2);
        return p;
    }

    @Test void arrivesWithinRange() {
        NavProgress p = started(2, 100);
        assertEquals(NavProgress.Result.RUNNING, p.update(20, 64, 10, 1));
        assertEquals(NavProgress.Result.ARRIVED, p.update(12, 64, 10, 2));
        assertEquals(NavProgress.Result.RUNNING, p.update(12, 65, 11, 3)); // 4+1+1=6 > 4
    }

    @Test void rangeZeroMeansExactBlock() {
        NavProgress p = started(0, 100);
        assertEquals(NavProgress.Result.RUNNING, p.update(11, 64, 10, 1));
        assertEquals(NavProgress.Result.ARRIVED, p.update(10, 64, 10, 2));
    }

    @Test void stuckWhenNoProgressForTimeout() {
        NavProgress p = started(1, 40);
        assertEquals(NavProgress.Result.RUNNING, p.update(30, 64, 10, 0));
        assertEquals(NavProgress.Result.RUNNING, p.update(30, 64, 10, 40));
        assertEquals(NavProgress.Result.STUCK, p.update(30, 64, 10, 41));
    }

    @Test void progressResetsStuckTimer() {
        NavProgress p = started(1, 40);
        p.update(30, 64, 10, 0);
        p.update(28, 64, 10, 35); // 2 blocks closer
        assertEquals(NavProgress.Result.RUNNING, p.update(28, 64, 10, 70));
        assertEquals(NavProgress.Result.STUCK, p.update(28, 64, 10, 76));
    }

    @Test void smallWigglesAreNotProgress() {
        NavProgress p = started(1, 40);
        p.update(30, 64, 10, 0);
        p.update(30, 64, 11, 20); // sideways, not closer
        assertEquals(NavProgress.Result.STUCK, p.update(30, 64, 10, 41));
    }

    @Test void knockbackResetKeepsGoing() {
        NavProgress p = started(1, 40);
        p.update(30, 64, 10, 0);
        p.resetProgress(39);
        assertEquals(NavProgress.Result.RUNNING, p.update(40, 64, 10, 60));
    }

    @Test void calcRetryBudget() {
        NavProgress p = started(1, 40);
        assertTrue(p.onCalcFailed());
        assertTrue(p.onCalcFailed());
        assertFalse(p.onCalcFailed());
        assertEquals(3, p.calcFailures());
    }

    @Test void restartClearsState() {
        NavProgress p = started(1, 40);
        p.onCalcFailed(); p.onCalcFailed(); p.onCalcFailed();
        p.start(0, 0, 0, 1, 100, 40, 2);
        assertEquals(0, p.calcFailures());
        assertEquals("0 0 0", p.targetText());
    }
}
