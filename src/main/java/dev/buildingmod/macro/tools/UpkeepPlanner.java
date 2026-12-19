package dev.buildingmod.macro.tools;

import java.util.Set;

/**
 * Pure decision of what tool upkeep does next for one block. The order is the cheapest reliable way
 * first: use a tool we have, restock it from its item source, craft one, mend a worn one with XP
 * bottles, combine two worn ones at an anvil/grindstone. A step that already failed in this attempt
 * is skipped.
 */
public final class UpkeepPlanner {
    private UpkeepPlanner() {}

    public enum Step { USE, NO_TOOL_NEEDED, RESTOCK, CRAFT, MEND, COMBINE, FAIL }

    /** What is possible right now (computed by the caller from the world). */
    public record Options(boolean usableInInventory, boolean toolRequired, boolean restock, boolean craft,
                          boolean mend, boolean combine) {}

    public static Step next(Options o, Set<Step> failed) {
        if (o.usableInInventory()) return Step.USE;
        if (!o.toolRequired()) return Step.NO_TOOL_NEEDED;
        if (o.restock() && !failed.contains(Step.RESTOCK)) return Step.RESTOCK;
        if (o.craft() && !failed.contains(Step.CRAFT)) return Step.CRAFT;
        if (o.mend() && !failed.contains(Step.MEND)) return Step.MEND;
        if (o.combine() && !failed.contains(Step.COMBINE)) return Step.COMBINE;
        return Step.FAIL;
    }

    /**
     * Should we get a spare now? Only with exactly one usable tool left, a cheap way to get one, and not
     * if we already tried for this kind in the last `cooldownTicks`.
     */
    public static boolean wantSpare(int usableCount, boolean cheapWay, long now, long lastTry, long cooldownTicks) {
        return usableCount == 1 && cheapWay && now - lastTry >= cooldownTicks;
    }

    /**
     * Durability (percent left) at or below which the last tool gets a spare. A fetch for a spare is a
     * trip away from the build (a pause in the run), so it waits until the tool is really wearing out
     * instead of going every few minutes while it is still almost new.
     */
    public static final int SPARE_AT_PERCENT = 40;

    /** {@link #wantSpare(int, boolean, long, long, long)} and the tool in hand is at or below {@link #SPARE_AT_PERCENT}. */
    public static boolean wantSpare(int usableCount, boolean cheapWay, long now, long lastTry, long cooldownTicks,
                                    int heldPercentLeft) {
        return heldPercentLeft <= SPARE_AT_PERCENT && wantSpare(usableCount, cheapWay, now, lastTry, cooldownTicks);
    }

    /** Mending with XP bottles: keep going until this percent of durability is back. */
    public static final int MEND_TARGET_PERCENT = 60;

    public static boolean mendDone(int percentLeft, int bottlesLeft) {
        return percentLeft >= MEND_TARGET_PERCENT || bottlesLeft <= 0;
    }
}
