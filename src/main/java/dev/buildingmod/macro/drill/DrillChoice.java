package dev.buildingmod.macro.drill;

import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * Which special tool to mine one block with. Pure logic, unit-tested.
 *
 * <ol>
 *   <li>The biggest area tool (drill) whose whole cube is safe AND that takes at least one more block
 *       than the target (instamine first when sizes are equal).</li>
 *   <li>Else an instamine tool that breaks just the one block.</li>
 *   <li>Else a safe drill anyway (it is still a tool the player set up for mining).</li>
 *   <li>Else none (-1): the normal tool logic picks a pickaxe/shovel/axe.</li>
 * </ol>
 */
public final class DrillChoice {
    private DrillChoice() {}

    /** A usable special tool in the inventory. */
    public record Option(int slot, int size, boolean instamine) {}

    /**
     * @param safe   size -> no cell of the cube of that size around the target is protected
     * @param blocks size -> how many non-air blocks the cube would break (target included)
     * @return the inventory slot to hold, or -1
     */
    public static int pick(List<Option> tools, IntPredicate safe, IntUnaryOperator blocks) {
        List<Option> areas = tools.stream().filter(o -> o.size() > 1)
                .sorted(Comparator.comparingInt(Option::size).reversed()
                        .thenComparing(o -> !o.instamine()))
                .toList();
        Option safeArea = null;
        for (Option o : areas) {
            if (!safe.test(o.size())) continue;
            if (blocks.applyAsInt(o.size()) > 1) return o.slot();
            if (safeArea == null) safeArea = o;
        }
        for (Option o : tools) if (o.size() <= 1 && o.instamine()) return o.slot();
        return safeArea == null ? -1 : safeArea.slot();
    }
}
