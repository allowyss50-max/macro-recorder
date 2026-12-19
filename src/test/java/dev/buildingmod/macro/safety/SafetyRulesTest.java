package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.safety.SafetyRules.Cell;
import dev.buildingmod.macro.safety.SafetyRules.Fill;
import org.junit.jupiter.api.Test;

import static dev.buildingmod.macro.safety.SafetyRules.decideFill;
import static org.junit.jupiter.api.Assertions.*;

class SafetyRulesTest {
    @Test
    void healthBelowOneHeart() {
        assertTrue(SafetyRules.healthTooLow(1.5f));
        assertTrue(SafetyRules.healthTooLow(0.5f));
        assertFalse(SafetyRules.healthTooLow(2f));
        assertFalse(SafetyRules.healthTooLow(20f));
        assertFalse(SafetyRules.healthTooLow(0f), "dead players get the death screen");
    }

    @Test
    void autoEatThreshold() {
        assertTrue(SafetyRules.shouldStartEating(true, 12, 12));
        assertTrue(SafetyRules.shouldStartEating(true, 3, 12));
        assertFalse(SafetyRules.shouldStartEating(true, 13, 12));
        assertFalse(SafetyRules.shouldStartEating(false, 2, 12));
        assertFalse(SafetyRules.shouldStartEating(true, 20, 20));
        assertTrue(SafetyRules.keepEating(19));
        assertFalse(SafetyRules.keepEating(20));
    }

    @Test
    void foodScorePrefersSteakOverBread() {
        assertTrue(SafetyRules.foodScore(8, 12.8f) > SafetyRules.foodScore(5, 6f));
    }

    @Test
    void durability() {
        assertEquals(100, SafetyRules.durabilityPercentLeft(0, 250));
        assertEquals(8, SafetyRules.durabilityPercentLeft(228, 250));
        assertEquals(10, SafetyRules.durabilityPercentLeft(225, 250));
        assertEquals(0, SafetyRules.durabilityPercentLeft(300, 250));
        assertTrue(SafetyRules.toolTooWorn(true, 228, 250, 10));
        assertFalse(SafetyRules.toolTooWorn(true, 225, 250, 10));
        assertFalse(SafetyRules.toolTooWorn(false, 0, 0, 10));
        assertFalse(SafetyRules.toolTooWorn(true, 249, 250, 0), "0 disables the guard");
    }

    @Test
    void pushReasonNamesTheCause() {
        assertTrue(SafetyRules.pushReason(false, true, false, false, true, 2.5).contains("water"));
        assertTrue(SafetyRules.pushReason(false, true, true, false, true, 2.5).contains("falling block"));
        assertTrue(SafetyRules.pushReason(true, false, false, false, true, 2.5).contains("lava"));
        assertTrue(SafetyRules.pushReason(false, false, false, true, true, 2.5).contains("damage"));
        assertTrue(SafetyRules.pushReason(false, false, false, false, true, 2.5).contains("2.5"));
    }

    @Test
    void liquidFromAboveIsToppedOff() {
        assertEquals(Fill.ABOVE_HEAD, decideFill(Cell.LAVA_FLOW, Cell.AIR, Cell.AIR, Cell.SOLID, Cell.SOLID, false, false));
        assertEquals(Fill.ABOVE_HEAD, decideFill(Cell.WATER_SOURCE, Cell.AIR, Cell.AIR, Cell.SOLID, Cell.SOLID, true, false));
    }

    @Test
    void lavaInTheWayIsFilled() {
        assertEquals(Fill.AHEAD_FEET, decideFill(Cell.AIR, Cell.AIR, Cell.LAVA_SOURCE, Cell.SOLID, Cell.SOLID, true, false));
        assertEquals(Fill.AHEAD_HEAD, decideFill(Cell.AIR, Cell.LAVA_FLOW, Cell.AIR, Cell.SOLID, Cell.SOLID, true, false));
        assertEquals(Fill.AHEAD_FEET, decideFill(Cell.AIR, Cell.AIR, Cell.LAVA_FLOW, Cell.SOLID, Cell.SOLID, true, true));
    }

    @Test
    void poolsAndHolesAreBridged() {
        assertEquals(Fill.AHEAD_BELOW, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.LAVA_SOURCE, Cell.LAVA_SOURCE, true, false));
        assertEquals(Fill.AHEAD_BELOW, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.WATER_SOURCE, Cell.SOLID, true, false));
        assertEquals(Fill.AHEAD_BELOW, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.AIR, Cell.AIR, true, false));
    }

    @Test
    void normalTerrainIsLeftAlone() {
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.SOLID, Cell.SOLID, true, false));
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.AIR, Cell.SOLID, true, false), "1-block step down");
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.AIR, Cell.AIR, true, true), "recording goes down");
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.WATER_SOURCE, Cell.SOLID, Cell.SOLID, true, false), "swim through water");
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.AIR, Cell.LAVA_SOURCE, Cell.SOLID, false, false), "standing still");
        assertEquals(Fill.NONE, decideFill(Cell.AIR, Cell.AIR, Cell.SOLID, Cell.AIR, Cell.AIR, true, false), "wall ahead");
    }
}
