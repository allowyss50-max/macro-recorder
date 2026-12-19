package dev.buildingmod.macro.clear;

import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.v4.AreaMath;
import dev.buildingmod.macro.drill.BreakRules;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * X5: what to break so the build's box is empty before building. Pure logic (the world is seen through
 * {@link BreakRules.Cells}), unit-tested.
 *
 * Cleared: every block inside the box that is not already the block the build wants there (base id).
 * Kept: air, liquids and waterlogged blocks, block entities (chests, furnaces, beds, signs...), blocks that
 * can't be broken (bedrock, barriers), and everything outside the box. With a drill (size 3 or 5) the
 * breaks are chosen with {@link AreaMath#cover}: as few as possible, and a drill cube never touches a
 * protected block ({@link BreakRules}, clearing mode).
 */
public final class ClearPlan {
    private ClearPlan() {}

    /** blocks = how many blocks must go; breaks = the blocks to mine, in order (top layer first). */
    public record Result(int blocks, List<Long> breaks, int drillBreaks) {}

    /** null = part of the box is not loaded yet (walk closer and ask again). */
    public static Result plan(BreakRules.Cells w, Map<Long, String> wanted, int[] box, Set<Long> standOn, int size) {
        Set<Long> toClear = new HashSet<>();
        for (int y = box[1]; y <= box[4]; y++)
            for (int x = box[0]; x <= box[3]; x++)
                for (int z = box[2]; z <= box[5]; z++) {
                    long c = AreaMath.key(x, y, z);
                    if (!w.loaded(c)) return null;
                    if (mustGo(w, wanted, c)) toClear.add(c);
                }
        BreakRules.Job job = new BreakRules.Job(wanted, box, standOn, Long.MIN_VALUE, true);
        LongPredicate prot = BreakRules.predicate(w, job);
        List<AreaMath.Break> cover = AreaMath.cover(toClear, size, prot);
        List<Long> out = new ArrayList<>(cover.size());
        int drill = 0;
        for (AreaMath.Break b : cover) {
            out.add(b.center());
            if (b.area()) drill++;
        }
        return new Result(toClear.size(), out, drill);
    }

    static boolean mustGo(BreakRules.Cells w, Map<Long, String> wanted, long c) {
        if (w.air(c) || w.liquid(c) || w.blockEntity(c) || w.unbreakable(c)) return false;
        String want = wanted.get(c);
        return want == null || !BlockIds.baseId(want).equals(w.baseId(c));
    }

    /** The chat line for a clearing pass. */
    public static String summary(int pass, int blocks, int breaks, int drillBreaks, int size) {
        if (pass > 1) {
            return "§e[Macro] Clearing again: " + blocks + " block" + (blocks == 1 ? "" : "s") + " still in the way.";
        }
        String s = "§e[Macro] Clearing the build area first: " + blocks + " block" + (blocks == 1 ? "" : "s") + " in the way";
        if (drillBreaks > 0) {
            s += ", " + breaks + " break" + (breaks == 1 ? "" : "s") + " with your " + size + "×" + size + "×" + size + " drill";
        }
        return s + ".";
    }
}
