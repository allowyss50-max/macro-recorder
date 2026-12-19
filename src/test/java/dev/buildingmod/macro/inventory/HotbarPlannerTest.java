package dev.buildingmod.macro.inventory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HotbarPlannerTest {
    private static String[] inv() {
        String[] a = new String[36];
        java.util.Arrays.fill(a, "");
        return a;
    }

    @Test
    void alreadySelected() {
        String[] a = inv();
        a[3] = "minecraft:cobblestone";
        var p = HotbarPlanner.plan(a, 3, "minecraft:cobblestone", i -> false);
        assertEquals(HotbarPlanner.Plan.Kind.ALREADY_SELECTED, p.kind());
    }

    @Test
    void selectsOtherHotbarSlot() {
        String[] a = inv();
        a[5] = "minecraft:cobblestone";
        var p = HotbarPlanner.plan(a, 0, "minecraft:cobblestone", i -> false);
        assertEquals(HotbarPlanner.Plan.Kind.SELECT, p.kind());
        assertEquals(5, p.hotbarSlot());
    }

    @Test
    void swapsFromInventoryIntoEmptySlot() {
        String[] a = inv();
        for (int i = 0; i < 9; i++) a[i] = "minecraft:dirt";
        a[6] = "";
        a[20] = "minecraft:cobblestone";
        var p = HotbarPlanner.plan(a, 2, "minecraft:cobblestone", i -> false);
        assertEquals(HotbarPlanner.Plan.Kind.SWAP, p.kind());
        assertEquals(20, p.from());
        assertEquals(6, p.hotbarSlot());
    }

    @Test
    void refillGoesBackIntoTheSlotThatRanOut() {
        String[] a = inv();
        a[0] = "minecraft:dirt";
        // slots 1 and 4 are empty; 4 is selected (its stack just ran out): refill there, the hand stays put
        a[2] = a[3] = a[5] = a[6] = a[7] = a[8] = "minecraft:dirt";
        a[17] = "minecraft:cobblestone";
        var p = HotbarPlanner.plan(a, 4, "minecraft:cobblestone", i -> false);
        assertEquals(HotbarPlanner.Plan.Kind.SWAP, p.kind());
        assertEquals(4, p.hotbarSlot());
    }

    @Test
    void fullHotbarAvoidsProtectedSelectedSlot() {
        String[] a = inv();
        for (int i = 0; i < 9; i++) a[i] = "minecraft:dirt";
        a[30] = "minecraft:cobblestone";
        var p = HotbarPlanner.plan(a, 0, "minecraft:cobblestone", i -> i < 3);
        assertEquals(3, p.hotbarSlot());
        var q = HotbarPlanner.plan(a, 4, "minecraft:cobblestone", i -> i < 3);
        assertEquals(4, q.hotbarSlot());
    }

    @Test
    void notFound() {
        assertEquals(HotbarPlanner.Plan.Kind.NOT_FOUND, HotbarPlanner.plan(inv(), 0, "minecraft:stone", i -> false).kind());
    }

    @Test
    void bestToolPrefersCorrectForDrops() {
        float[] speeds = {1f, 8f, 4f};
        boolean[] drops = {false, false, true};
        boolean[] usable = {true, true, true};
        assertEquals(2, HotbarPlanner.bestTool(speeds, drops, usable));
        assertEquals(1, HotbarPlanner.bestTool(speeds, new boolean[3], usable));
        assertEquals(-1, HotbarPlanner.bestTool(new float[]{1f, 1f}, new boolean[2], new boolean[]{true, true}));
        assertEquals(-1, HotbarPlanner.bestTool(speeds, drops, new boolean[3]));
    }
}
