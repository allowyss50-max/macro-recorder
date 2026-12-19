package dev.buildingmod.macro.safety;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StuckTrackerTest {
    @Test
    void countsWhileNothingMoves() {
        StuckTracker t = new StuckTracker();
        assertEquals(0, t.update(0, 64, 0, 5, 64, 0));
        assertEquals(1, t.update(0.05, 64, 0, 5, 64, 0));
        assertEquals(2, t.update(0.05, 64, 0, 5, 64, 0));
    }

    @Test
    void movingOrNewTargetResets() {
        StuckTracker t = new StuckTracker();
        t.update(0, 64, 0, 5, 64, 0);
        t.update(0, 64, 0, 5, 64, 0);
        assertEquals(0, t.update(1, 64, 0, 5, 64, 0), "player moved");
        t.update(1, 64, 0, 5, 64, 0);
        assertEquals(0, t.update(1, 64, 0, 6, 64, 0), "executor moved on");
    }

    @Test
    void waitingAtTheTargetIsNotStuck() {
        StuckTracker t = new StuckTracker();
        for (int i = 0; i < 100; i++) assertEquals(0, t.update(5, 64, 0, 5.2, 64, 0));
    }
}
