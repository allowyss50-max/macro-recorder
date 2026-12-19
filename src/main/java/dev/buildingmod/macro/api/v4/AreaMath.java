package dev.buildingmod.macro.api.v4;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Pure math for area tools (drills that break a 3x3x3 or 5x5x5 cube around the mined block, which is
 * the centre). No Minecraft classes, unit-tested.
 *
 * Cells are packed into a long like Minecraft's BlockPos.asLong (x and z 26 bits, y 12 bits).
 */
public final class AreaMath {
    private AreaMath() {}

    private static final int XZ_BITS = 26, Y_BITS = 12;
    private static final long XZ_MASK = (1L << XZ_BITS) - 1, Y_MASK = (1L << Y_BITS) - 1;
    private static final int X_SHIFT = Y_BITS + XZ_BITS, Z_SHIFT = Y_BITS;

    public static long key(int x, int y, int z) {
        return ((long) x & XZ_MASK) << X_SHIFT | ((long) z & XZ_MASK) << Z_SHIFT | ((long) y & Y_MASK);
    }

    public static int x(long k) { return (int) (k << (64 - X_SHIFT - XZ_BITS) >> (64 - XZ_BITS)); }
    public static int y(long k) { return (int) (k << (64 - Y_BITS) >> (64 - Y_BITS)); }
    public static int z(long k) { return (int) (k << (64 - Z_SHIFT - XZ_BITS) >> (64 - XZ_BITS)); }

    /** 1 -> 0, 3 -> 1, 5 -> 2 (even sizes round down to the odd size below). */
    public static int radius(int size) {
        return Math.max(0, (size - 1) / 2);
    }

    /** Every cell of the cube of this size around the centre (the centre included). */
    public static long[] cube(long center, int size) {
        int r = radius(size);
        int n = 2 * r + 1;
        long[] out = new long[n * n * n];
        int cx = x(center), cy = y(center), cz = z(center), i = 0;
        for (int dy = -r; dy <= r; dy++)
            for (int dx = -r; dx <= r; dx++)
                for (int dz = -r; dz <= r; dz++) out[i++] = key(cx + dx, cy + dy, cz + dz);
        return out;
    }

    /** True if no cell of the cube around centre is protected. */
    public static boolean safe(long center, int size, LongPredicate isProtected) {
        for (long c : cube(center, size)) if (isProtected.test(c)) return false;
        return true;
    }

    /** One planned break: the block to mine, and whether to mine it with the area tool. */
    public record Break(long center, boolean area) {}

    /**
     * Fewest breaks that remove every cell in {@code toClear} with an area tool of {@code size}.
     * A centre must be a cell that still needs clearing (you can only mine a block that is there), and
     * its cube must not touch a protected cell. Greedy set cover (lazy priority queue), which is close to
     * optimal for cubes. No chosen centre lies inside another chosen cube, so the breaks can run in any
     * order; they are returned top layer first (falling blocks land in space that is cleared later), in a
     * back-and-forth walk inside a layer. Cells that no safe cube can take come out as single breaks.
     */
    public static List<Break> cover(Set<Long> toClear, int size, LongPredicate isProtected) {
        List<Break> out = new ArrayList<>();
        if (toClear.isEmpty()) return out;
        Set<Long> left = new HashSet<>(toClear);
        if (radius(size) > 0) {
            record Cand(long center, int score) {}
            PriorityQueue<Cand> pq = new PriorityQueue<>(Comparator.comparingInt(Cand::score).reversed()
                    .thenComparingLong(Cand::center));
            for (long c : toClear) {
                if (!safe(c, size, isProtected)) continue;
                int s = score(c, size, left);
                if (s > 1) pq.add(new Cand(c, s));
            }
            while (!pq.isEmpty()) {
                Cand top = pq.poll();
                if (!left.contains(top.center())) continue; // already removed by an earlier cube
                int now = score(top.center(), size, left);
                if (now <= 1) continue;
                if (!pq.isEmpty() && now < pq.peek().score()) {
                    pq.add(new Cand(top.center(), now)); // stale score: put it back
                    continue;
                }
                out.add(new Break(top.center(), true));
                for (long c : cube(top.center(), size)) left.remove(c);
            }
        }
        for (long c : left) out.add(new Break(c, false));
        sortTopDown(out);
        return out;
    }

    /** How many still-to-clear cells a cube at centre removes. */
    static int score(long center, int size, Set<Long> left) {
        int n = 0;
        for (long c : cube(center, size)) if (left.contains(c)) n++;
        return n;
    }

    /** Top layer first; inside a layer rows by x, z back and forth (serpentine) to keep walks short. */
    static void sortTopDown(List<Break> list) {
        list.sort((a, b) -> {
            int ya = y(a.center()), yb = y(b.center());
            if (ya != yb) return Integer.compare(yb, ya);
            int xa = x(a.center()), xb = x(b.center());
            if (xa != xb) return Integer.compare(xa, xb);
            int dir = (Math.floorMod(xa, 2) == 0) ? 1 : -1;
            return dir * Integer.compare(z(a.center()), z(b.center()));
        });
    }
}
