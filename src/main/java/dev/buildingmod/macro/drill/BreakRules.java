package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.v4.AreaMath;

import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Which blocks a drill may never take with it (docs/SPEC.md "v4", protected blocks). Pure logic: the world
 * is seen through {@link Cells}, so the rules are unit-tested without Minecraft.
 *
 * A cell is protected when:
 * <ul>
 *   <li>its chunk is not loaded (we can't see what is there);</li>
 *   <li>it is a block the player stands on;</li>
 *   <li>it holds a liquid, or a block entity (chest, furnace, sign, bed, shulker box...);</li>
 *   <li>in a build: the world already has the block the build wants there (base id equal);</li>
 *   <li>in a build: it is outside the build box and not air (terrain, the neighbour's house...);</li>
 *   <li>in a build, when NOT clearing: it is inside the box but the build wants nothing there
 *       (only wrong build blocks and air may go).</li>
 * </ul>
 * Air is never protected. The block being mined itself (target) is only protected by the first rule:
 * it breaks anyway, drill or not.
 */
public final class BreakRules {
    private BreakRules() {}

    /** The world, cell by cell (AreaMath keys). */
    public interface Cells {
        boolean loaded(long cell);
        boolean air(long cell);
        boolean liquid(long cell);
        boolean blockEntity(long cell);
        /** "minecraft:stone" (no state properties). */
        String baseId(long cell);
        /** Can't be broken by hand at all (bedrock, barriers, end portal frame...). */
        default boolean unbreakable(long cell) {
            return false;
        }
    }

    /**
     * What is being done. wanted/box come from BuildRun (box = minX, minY, minZ, maxX, maxY, maxZ; empty
     * wanted = not a build). target = the block being mined (Long.MIN_VALUE = none).
     */
    public record Job(Map<Long, String> wanted, int[] box, Set<Long> standOn, long target, boolean clearing) {
        public boolean isBuild() {
            return wanted != null && !wanted.isEmpty();
        }

        boolean inBox(long c) {
            int x = AreaMath.x(c), y = AreaMath.y(c),
                    z = AreaMath.z(c);
            return box != null && x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5];
        }
    }

    public static boolean isProtected(long c, Cells w, Job job) {
        if (!w.loaded(c)) return true;
        if (c == job.target()) return false;
        if (job.standOn() != null && job.standOn().contains(c)) return true;
        if (w.liquid(c) || w.blockEntity(c)) return true;
        if (w.air(c)) return false;
        if (!job.isBuild()) return false;
        String want = job.wanted().get(c);
        if (want != null && BlockIds.baseId(want).equals(w.baseId(c))) return true; // already right
        if (!job.inBox(c)) return true;                                               // not ours
        if (job.clearing()) return false;
        return want == null;
    }

    public static LongPredicate predicate(Cells w, Job job) {
        return c -> isProtected(c, w, job);
    }
}
