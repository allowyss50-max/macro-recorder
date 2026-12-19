package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.tools.UpkeepPlanner.Options;
import dev.buildingmod.macro.tools.UpkeepPlanner.Step;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ToolsLogicTest {
    static final Set<Step> NONE = EnumSet.noneOf(Step.class);

    @Test
    void usesToolWhenOneIsUsable() {
        assertEquals(Step.USE, UpkeepPlanner.next(new Options(true, true, true, true, true, true), NONE));
    }

    @Test
    void handIsFineWhenNoToolRequired() {
        assertEquals(Step.NO_TOOL_NEEDED, UpkeepPlanner.next(new Options(false, false, true, true, true, true), NONE));
    }

    @Test
    void fallbackOrderSkipsFailedSteps() {
        Options all = new Options(false, true, true, true, true, true);
        assertEquals(Step.RESTOCK, UpkeepPlanner.next(all, NONE));
        assertEquals(Step.CRAFT, UpkeepPlanner.next(all, EnumSet.of(Step.RESTOCK)));
        assertEquals(Step.MEND, UpkeepPlanner.next(all, EnumSet.of(Step.RESTOCK, Step.CRAFT)));
        assertEquals(Step.COMBINE, UpkeepPlanner.next(all, EnumSet.of(Step.RESTOCK, Step.CRAFT, Step.MEND)));
        assertEquals(Step.FAIL, UpkeepPlanner.next(all, EnumSet.of(Step.RESTOCK, Step.CRAFT, Step.MEND, Step.COMBINE)));
        assertEquals(Step.FAIL, UpkeepPlanner.next(new Options(false, true, false, false, false, false), NONE));
        assertEquals(Step.MEND, UpkeepPlanner.next(new Options(false, true, false, false, true, true), NONE));
    }

    @Test
    void spareOnlyWithOneLeftAndAfterCooldown() {
        assertTrue(UpkeepPlanner.wantSpare(1, true, 10_000, 0, 6000));
        assertFalse(UpkeepPlanner.wantSpare(2, true, 10_000, 0, 6000));
        assertFalse(UpkeepPlanner.wantSpare(1, false, 10_000, 0, 6000));
        assertFalse(UpkeepPlanner.wantSpare(1, true, 10_000, 5_000, 6000));
        // No trip for a spare (a pause in the run) while the last tool is still in good shape.
        assertFalse(UpkeepPlanner.wantSpare(1, true, 10_000, 0, 6000, 90));
        assertTrue(UpkeepPlanner.wantSpare(1, true, 10_000, 0, 6000, UpkeepPlanner.SPARE_AT_PERCENT));
        assertFalse(UpkeepPlanner.wantSpare(2, true, 10_000, 0, 6000, 10));
    }

    @Test
    void mendStopsAtTargetOrNoBottles() {
        assertFalse(UpkeepPlanner.mendDone(30, 5));
        assertTrue(UpkeepPlanner.mendDone(60, 5));
        assertTrue(UpkeepPlanner.mendDone(30, 0));
    }

    @Test
    void nearlyWornKeepsMarginAboveSafetyFloor() {
        // diamond pickaxe 1561, floor 10% = 157 uses, +2 margin = 159
        assertFalse(Wear.nearlyWorn(0, 1561, 10));
        assertFalse(Wear.nearlyWorn(1561 - 160, 1561, 10));
        assertTrue(Wear.nearlyWorn(1561 - 159, 1561, 10));
        // floor 0% still never uses the last hit: floor 1 + margin 2
        assertTrue(Wear.nearlyWorn(59 - 3, 59, 0));
        assertFalse(Wear.nearlyWorn(59 - 4, 59, 0));
        assertFalse(Wear.nearlyWorn(5, 0, 10)); // unbreakable
    }

    @Test
    void menuSlotMapping() {
        assertEquals(36, Wear.inventoryMenuSlot(0));
        assertEquals(44, Wear.inventoryMenuSlot(8));
        assertEquals(9, Wear.inventoryMenuSlot(9));
        assertEquals(30, Wear.stationMenuSlot(0));
        assertEquals(3, Wear.stationMenuSlot(9));
        assertEquals(29, Wear.stationMenuSlot(35));
    }

    @Test
    void toolKindsAndTiers() {
        assertEquals(ToolKind.PICKAXE, ToolKind.of("minecraft:diamond_pickaxe"));
        assertEquals(ToolKind.AXE, ToolKind.of("minecraft:wooden_axe"));
        assertNull(ToolKind.of("minecraft:pickaxe"));
        assertNull(ToolKind.of("minecraft:diamond_sword"));
        assertEquals("minecraft:netherite_shovel", ToolKind.SHOVEL.itemIds().get(0));
        assertTrue(ToolKind.HOE.tierRank("minecraft:diamond_hoe") < ToolKind.HOE.tierRank("minecraft:stone_hoe"));
        assertEquals(Integer.MAX_VALUE, ToolKind.HOE.tierRank("minecraft:diamond_axe"));
    }
}
