package dev.buildingmod.macro.clear;

import dev.buildingmod.macro.api.v4.AreaMath;
import dev.buildingmod.macro.drill.FakeWorld;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ClearPlanTest {
    static long k(int x, int y, int z) {
        return AreaMath.key(x, y, z);
    }

    /** Box 0..5 x 0..5 x 0..5 full of dirt, the build wants a stone floor at y = 0 (already there in one corner). */
    static FakeWorld dirtCube() {
        FakeWorld w = new FakeWorld().fill(-2, -2, -2, 7, 7, 7, "minecraft:dirt");
        w.set(0, 0, 0, "minecraft:stone");
        return w;
    }

    static Map<Long, String> floor() {
        Map<Long, String> wanted = new HashMap<>();
        for (int x = 0; x <= 5; x++) for (int z = 0; z <= 5; z++) wanted.put(k(x, 0, z), "minecraft:stone");
        wanted.put(k(0, 5, 0), "minecraft:glass");
        return wanted;
    }

    static final int[] BOX = {0, 0, 0, 5, 5, 5};

    /** Applies the breaks (a drill break removes every unprotected cube cell) and returns the world. */
    static void apply(FakeWorld w, ClearPlan.Result r, int size, Map<Long, String> wanted) {
        for (long c : r.breaks()) {
            boolean drill = size > 1 && AreaMath.safe(c, size,
                    dev.buildingmod.macro.drill.BreakRules.predicate(w,
                            new dev.buildingmod.macro.drill.BreakRules.Job(wanted, BOX, Set.of(), c, true)));
            if (drill) for (long q : AreaMath.cube(c, size)) { if (!w.unbreakable(q)) w.blocks.remove(q); }
            else w.blocks.remove(c);
        }
    }

    @Test
    void clearsEverythingButRightBlocksAndNeverTouchesOutside() {
        for (int size : new int[]{1, 3, 5}) {
            FakeWorld w = dirtCube();
            w.set(2, 2, 2, "minecraft:chest").set(3, 3, 3, "minecraft:water").set(4, 4, 4, "minecraft:bedrock");
            Map<Long, String> wanted = floor();
            ClearPlan.Result r = ClearPlan.plan(w, wanted, BOX, Set.of(), size);
            assertNotNull(r);
            assertEquals(216 - 1 - 3, r.blocks(), "size " + size);
            apply(w, r, size, wanted);
            for (int x = -2; x <= 7; x++) for (int y = -2; y <= 7; y++) for (int z = -2; z <= 7; z++) {
                long c = k(x, y, z);
                boolean in = x >= 0 && x <= 5 && y >= 0 && y <= 5 && z >= 0 && z <= 5;
                if (!in) assertEquals("minecraft:dirt", w.blocks.get(c), "outside the box must stay, size " + size);
            }
            assertEquals("minecraft:stone", w.blocks.get(k(0, 0, 0)), "already right stays");
            assertEquals("minecraft:chest", w.blocks.get(k(2, 2, 2)));
            assertEquals("minecraft:water", w.blocks.get(k(3, 3, 3)));
            assertEquals("minecraft:bedrock", w.blocks.get(k(4, 4, 4)));
            int left = 0;
            for (int x = 0; x <= 5; x++) for (int y = 0; y <= 5; y++) for (int z = 0; z <= 5; z++)
                if ("minecraft:dirt".equals(w.blocks.get(k(x, y, z)))) left++;
            assertEquals(0, left, "box is clear, size " + size);
        }
    }

    @Test
    void drillsNeedFarFewerBreaks() {
        Map<Long, String> wanted = new HashMap<>();
        wanted.put(k(0, 0, 0), "minecraft:stone");
        // 9x9x9 box of dirt in open air (nothing around): a 3x3x3 drill needs 27 breaks
        FakeWorld w = new FakeWorld().fill(0, 0, 0, 8, 8, 8, "minecraft:dirt");
        int[] box = {0, 0, 0, 8, 8, 8};
        ClearPlan.Result one = ClearPlan.plan(w, wanted, box, Set.of(), 1);
        ClearPlan.Result three = ClearPlan.plan(w, wanted, box, Set.of(), 3);
        assertEquals(729, one.breaks().size());
        assertTrue(three.breaks().size() <= 40, "3x3x3: " + three.breaks().size());
        assertTrue(three.drillBreaks() > 0);
    }

    @Test
    void unloadedMeansAskAgain() {
        FakeWorld w = dirtCube();
        w.unloaded.add(k(5, 5, 5));
        assertNull(ClearPlan.plan(w, floor(), BOX, Set.of(), 3));
    }

    @Test
    void breaksGoTopLayerFirst() {
        FakeWorld w = new FakeWorld().fill(0, 0, 0, 4, 4, 4, "minecraft:sand");
        ClearPlan.Result r = ClearPlan.plan(w, Map.of(k(9, 9, 9), "minecraft:stone"), new int[]{0, 0, 0, 4, 4, 4}, Set.of(), 1);
        List<Long> b = r.breaks();
        for (int i = 1; i < b.size(); i++) assertTrue(AreaMath.y(b.get(i - 1)) >= AreaMath.y(b.get(i)));
    }

    @Test
    void summaryTalksPlainly() {
        assertEquals("§e[Macro] Clearing the build area first: 120 blocks in the way.", ClearPlan.summary(1, 120, 120, 0, 1));
        assertTrue(ClearPlan.summary(1, 120, 9, 8, 3).contains("9 breaks with your 3×3×3 drill"));
        assertTrue(ClearPlan.summary(2, 1, 1, 0, 1).contains("1 block still"));
    }
}
