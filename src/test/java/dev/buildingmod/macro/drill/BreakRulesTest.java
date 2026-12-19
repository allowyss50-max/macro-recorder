package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.v4.AreaMath;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BreakRulesTest {
    static long k(int x, int y, int z) {
        return AreaMath.key(x, y, z);
    }

    /** A build that wants stone at (0..2, 0, 0); box 0..2 x 0..2 x 0..2. */
    static BreakRules.Job build(long target, boolean clearing, Set<Long> standOn) {
        Map<Long, String> wanted = new HashMap<>();
        for (int x = 0; x <= 2; x++) wanted.put(k(x, 0, 0), "minecraft:stone");
        wanted.put(k(1, 2, 1), "minecraft:oak_stairs[facing=east]");
        return new BreakRules.Job(wanted, new int[]{0, 0, 0, 2, 2, 2}, standOn, target, clearing);
    }

    @Test
    void airIsNeverProtected() {
        FakeWorld w = new FakeWorld();
        assertFalse(BreakRules.isProtected(k(5, 5, 5), w, build(Long.MIN_VALUE, false, Set.of())));
    }

    @Test
    void unloadedLiquidChestAndFeetAreProtected() {
        FakeWorld w = new FakeWorld().set(1, 1, 1, "minecraft:water").set(1, 1, 2, "minecraft:chest");
        w.unloaded.add(k(2, 2, 2));
        BreakRules.Job outside = new BreakRules.Job(Map.of(), null, Set.of(k(0, 1, 0)), Long.MIN_VALUE, false);
        w.set(0, 1, 0, "minecraft:dirt");
        assertTrue(BreakRules.isProtected(k(2, 2, 2), w, outside));
        assertTrue(BreakRules.isProtected(k(1, 1, 1), w, outside));
        assertTrue(BreakRules.isProtected(k(1, 1, 2), w, outside));
        assertTrue(BreakRules.isProtected(k(0, 1, 0), w, outside), "block under the feet");
        w.set(3, 3, 3, "minecraft:stone");
        assertFalse(BreakRules.isProtected(k(3, 3, 3), w, outside), "plain stone outside a build may go");
    }

    @Test
    void buildBlocksThatAreAlreadyRightStay() {
        FakeWorld w = new FakeWorld().set(0, 0, 0, "minecraft:stone").set(1, 0, 0, "minecraft:dirt")
                .set(1, 2, 1, "minecraft:oak_stairs");
        assertTrue(BreakRules.isProtected(k(0, 0, 0), w, build(Long.MIN_VALUE, true, Set.of())));
        assertTrue(BreakRules.isProtected(k(1, 2, 1), w, build(Long.MIN_VALUE, true, Set.of())), "props don't matter");
        assertFalse(BreakRules.isProtected(k(1, 0, 0), w, build(Long.MIN_VALUE, false, Set.of())), "wrong block may go");
    }

    @Test
    void terrainOutsideTheBoxStays() {
        FakeWorld w = new FakeWorld().set(3, 0, 0, "minecraft:grass_block").set(-1, 1, 1, "minecraft:dirt");
        assertTrue(BreakRules.isProtected(k(3, 0, 0), w, build(Long.MIN_VALUE, true, Set.of())));
        assertTrue(BreakRules.isProtected(k(-1, 1, 1), w, build(Long.MIN_VALUE, false, Set.of())));
    }

    @Test
    void insideTheBoxOnlyWhenClearing() {
        FakeWorld w = new FakeWorld().set(2, 1, 2, "minecraft:dirt");
        assertFalse(BreakRules.isProtected(k(2, 1, 2), w, build(Long.MIN_VALUE, true, Set.of())));
        assertTrue(BreakRules.isProtected(k(2, 1, 2), w, build(Long.MIN_VALUE, false, Set.of())));
    }

    @Test
    void theTargetItselfIsFine() {
        FakeWorld w = new FakeWorld().set(5, 0, 0, "minecraft:stone");
        long t = k(5, 0, 0);
        assertFalse(BreakRules.isProtected(t, w, build(t, false, Set.of(t))));
        w.unloaded.add(t);
        assertTrue(BreakRules.isProtected(t, w, build(t, false, Set.of())));
    }
}
