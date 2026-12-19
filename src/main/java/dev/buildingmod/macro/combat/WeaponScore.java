package dev.buildingmod.macro.combat;

/**
 * Pure weapon ranking. We always wait for a full attack cooldown, so the useful number is damage per
 * second: damage per hit times attacks per second. Items below the durability floor are not used.
 */
public final class WeaponScore {
    private WeaponScore() {}

    /** Player base values without any item. */
    public static final double BASE_DAMAGE = 1.0;
    public static final double BASE_SPEED = 4.0;

    /**
     * @param bonusDamage sum of the item's additive attack damage modifiers (main hand)
     * @param bonusSpeed  sum of the item's additive attack speed modifiers (main hand), usually negative
     * @param maxDurability 0 for items that do not break
     * @param minDurabilityPercent keep tools above this percent of durability (Settings)
     * @return score (higher is better), or -1 if the item must not be used
     */
    public static double score(double bonusDamage, double bonusSpeed, int damageTaken, int maxDurability,
                               int minDurabilityPercent) {
        if (maxDurability > 0) {
            int left = maxDurability - damageTaken;
            if (left <= 1) return -1;
            if (left * 100.0 / maxDurability < minDurabilityPercent) return -1;
        }
        double damage = BASE_DAMAGE + bonusDamage;
        double speed = Math.max(0.1, BASE_SPEED + bonusSpeed);
        return damage * speed;
    }

    /** Score of an empty hand (or a non-weapon item): the baseline a weapon must beat. */
    public static double fist() {
        return BASE_DAMAGE * BASE_SPEED;
    }
}
