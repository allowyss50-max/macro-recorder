package dev.buildingmod.macro.api.v4;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AreaMathTest {
    @Test
    void keyRoundTrip() {
        int[][] cells = {{0, 0, 0}, {-1, -64, -1}, {123456, 319, -98765}, {-30000000, 5, 29999999}};
        for (int[] c : cells) {
            long k = AreaMath.key(c[0], c[1], c[2]);
            assertEquals(c[0], AreaMath.x(k));
            assertEquals(c[1], AreaMath.y(k));
            assertEquals(c[2], AreaMath.z(k));
        }
    }

    @Test
    void cubeSizes() {
        long c = AreaMath.key(5, 70, -3);
        assertEquals(1, AreaMath.cube(c, 1).length);
        assertEquals(27, AreaMath.cube(c, 3).length);
        assertEquals(125, AreaMath.cube(c, 5).length);
    }

    private static Set<Long> box(int x0, int y0, int z0, int x1, int y1, int z1) {
        Set<Long> s = new HashSet<>();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) s.add(AreaMath.key(x, y, z));
        return s;
    }

    @Test
    void coverNineByNineNeedsFewBreaksAndCoversAll() {
        Set<Long> clear = box(0, 0, 0, 8, 2, 8); // 9x3x9 = 243 cells, tiles exactly into 9 cubes of 3
        Set<Long> inside = new HashSet<>(clear);
        List<AreaMath.Break> plan = AreaMath.cover(clear, 3, c -> !inside.contains(c)); // anything outside protected
        Set<Long> removed = new HashSet<>();
        for (AreaMath.Break b : plan) {
            if (b.area()) for (long c : AreaMath.cube(b.center(), 3)) removed.add(c);
            else removed.add(b.center());
        }
        assertTrue(removed.containsAll(clear));
        assertTrue(plan.size() <= 12, "too many breaks: " + plan.size());
        for (AreaMath.Break b : plan) {
            if (!b.area()) continue;
            for (long c : AreaMath.cube(b.center(), 3)) assertTrue(inside.contains(c), "cube leaves the box");
        }
    }

    @Test
    void protectedCellsAreNeverInACube() {
        Set<Long> clear = box(0, 0, 0, 4, 0, 4);
        long keep = AreaMath.key(2, 0, 2);
        clear.remove(keep);
        Set<Long> inside = new HashSet<>(clear);
        List<AreaMath.Break> plan = AreaMath.cover(clear, 3, c -> c == keep);
        for (AreaMath.Break b : plan) {
            if (b.area()) for (long c : AreaMath.cube(b.center(), 3)) assertNotEquals(keep, c);
        }
    }

    @Test
    void noCentreInsideAnotherCube() {
        Set<Long> clear = box(0, 0, 0, 10, 4, 10);
        List<AreaMath.Break> plan = AreaMath.cover(clear, 5, c -> false);
        for (AreaMath.Break a : plan) for (AreaMath.Break b : plan) {
            if (a == b || !a.area()) continue;
            for (long c : AreaMath.cube(a.center(), 5)) assertNotEquals(b.center(), c);
        }
    }

    @Test
    void topLayerFirst() {
        Set<Long> clear = box(0, 0, 0, 2, 5, 2);
        List<AreaMath.Break> plan = AreaMath.cover(clear, 1, c -> false);
        for (int i = 1; i < plan.size(); i++) {
            assertTrue(AreaMath.y(plan.get(i - 1).center()) >= AreaMath.y(plan.get(i).center()));
        }
        assertEquals(clear.size(), plan.size());
    }
}
