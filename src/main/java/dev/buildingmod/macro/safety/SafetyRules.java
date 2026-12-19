package dev.buildingmod.macro.safety;

/**
 * Pure decision rules for the safety module (no Minecraft classes, so they are unit-tested).
 */
public final class SafetyRules {
    private SafetyRules() {}

    /** Health is "below 1 heart" (1 heart = 2 HP). Dead players (0 HP) are left to the death screen. */
    public static boolean healthTooLow(float health) {
        return health > 0f && health < 2f;
    }

    /** Start auto-eating when the food bar is at or below the threshold. */
    public static boolean shouldStartEating(boolean enabled, int food, int threshold) {
        return enabled && food <= threshold && food < 20;
    }

    /**
     * Keep eating until full. Vanilla refuses normal food at 20, and every bite also raises
     * saturation, so "eat until the bar is full" is the same as "eat until fully saturated" in practice.
     */
    public static boolean keepEating(int food) {
        return food < 20;
    }

    /** How good a food is; higher is better. Nutrition plus saturation, like most auto-eat mods. */
    public static float foodScore(int nutrition, float saturation) {
        return nutrition + saturation;
    }

    /** Percentage of durability left, 0..100. Items without durability count as 100. */
    public static int durabilityPercentLeft(int damage, int maxDamage) {
        if (maxDamage <= 0) return 100;
        int left = Math.max(0, maxDamage - damage);
        return (int) Math.floor(left * 100.0 / maxDamage);
    }

    /** True when a damageable tool is too worn to use (below the setting, e.g. 10%). */
    public static boolean toolTooWorn(boolean damageable, int damage, int maxDamage, int minPercent) {
        if (!damageable || maxDamage <= 0 || minPercent <= 0) return false;
        return durabilityPercentLeft(damage, maxDamage) < minPercent;
    }

    /** What pushed the player off the expected spot, as shown on the HUD. Most specific cause first. */
    public static String pushReason(boolean inLava, boolean inWater, boolean fallingBlockNearby,
                                    boolean tookDamage, boolean onGround, double distance) {
        String d = String.format(java.util.Locale.ROOT, "%.1f", distance);
        if (inLava) return "Stopped: fell into lava (" + d + " blocks off the recording)";
        if (fallingBlockNearby) return "Stopped: pushed by a falling block (" + d + " blocks off the recording)";
        if (inWater) return "Stopped: pushed by water (" + d + " blocks off the recording)";
        if (tookDamage) return "Stopped: knocked back by damage (" + d + " blocks off the recording)";
        if (!onGround) return "Stopped: fell or was launched off the path (" + d + " blocks off the recording)";
        return "Stopped: pushed off the recorded path (" + d + " blocks off)";
    }

    /** What a block cell is, as far as walking and liquids are concerned. */
    public enum Cell { SOLID, AIR, OTHER, WATER_SOURCE, WATER_FLOW, LAVA_SOURCE, LAVA_FLOW;
        boolean isLava() { return this == LAVA_SOURCE || this == LAVA_FLOW; }
        boolean isLiquid() { return isLava() || this == WATER_SOURCE || this == WATER_FLOW; }
    }

    /** Where to put a throwaway block, relative to the player. */
    public enum Fill { NONE, ABOVE_HEAD, AHEAD_HEAD, AHEAD_FEET, AHEAD_BELOW }

    /**
     * Liquid / ground rule:
     * liquid pouring from above -> top it off; lava in the way -> fill it in (so the source is
     * gone; water at body height is only swum through); liquid or a 2+ deep hole where the next step should be -> place the
     * top layer / bridge. A 1-block step down is left alone, and so is everything below when the
     * recording itself goes down here.
     */
    public static Fill decideFill(Cell aboveHead, Cell aheadHead, Cell aheadFeet, Cell aheadBelow,
                                  Cell aheadBelow2, boolean movingAhead, boolean goingDown) {
        if (aboveHead.isLiquid()) return Fill.ABOVE_HEAD;
        if (!movingAhead) return Fill.NONE;
        if (aheadHead.isLava()) return Fill.AHEAD_HEAD;
        if (aheadFeet.isLava()) return Fill.AHEAD_FEET;
        if (goingDown) return Fill.NONE;
        if (aheadFeet == Cell.SOLID) return Fill.NONE; // a wall, not a gap: navigation mines it
        if (aheadBelow.isLava() || aheadBelow == Cell.WATER_SOURCE) return Fill.AHEAD_BELOW;
        if (aheadBelow == Cell.AIR && aheadBelow2 == Cell.AIR) return Fill.AHEAD_BELOW;
        return Fill.NONE;
    }
}
