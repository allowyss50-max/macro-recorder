package dev.buildingmod.macro.inventory;

import java.util.Locale;

/**
 * Pure logic: may /shop buy once more? The running total lives in config.ItemSources (persisted,
 * reset from the settings screen). price = what the last purchase of this item cost, NaN if unknown
 * (first purchase: allowed while something is left of the limit).
 */
final class ShopBudget {
    private ShopBudget() {}

    /** null if allowed, otherwise the reason to stop. balance may be NaN (unknown). */
    static String check(double spent, double limit, double price, double balance) {
        if (limit <= 0) return "buying is off (spend limit is 0)";
        double next = Double.isNaN(price) ? 0 : price;
        if (spent >= limit - 1e-9 || spent + next > limit + 1e-9) {
            return Double.isNaN(price)
                    ? String.format(Locale.ROOT, "spend limit reached (%.2f of %.2f spent)", spent, limit)
                    : String.format(Locale.ROOT, "spend limit reached (%.2f of %.2f spent, next costs %.2f)", spent, limit, price);
        }
        if (!Double.isNaN(balance) && !Double.isNaN(price) && price > 0 && balance + 1e-9 < price) {
            return String.format(Locale.ROOT, "not enough money (%.2f, need %.2f)", balance, price);
        }
        return null;
    }
}
