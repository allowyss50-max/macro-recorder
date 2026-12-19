package dev.buildingmod.macro.tools;

/** Pure durability math. "Nearly worn" = within a couple of uses of safety's minimum, so we swap first. */
public final class Wear {
    private Wear() {}

    /** Extra uses kept above the safety floor, so we swap before ToolGuard has to stop the task. */
    public static final int MARGIN_USES = 2;

    public static int usesLeft(int damageTaken, int maxDurability) {
        return maxDurability - damageTaken;
    }

    /** Uses that must stay on the tool: minPercent of max, at least 1 (never use the last hit). */
    public static int floorUses(int maxDurability, int minPercent) {
        return Math.max(1, (int) Math.ceil(maxDurability * minPercent / 100.0));
    }

    /** True if the tool should not be used any more (or is about to reach that point). */
    public static boolean nearlyWorn(int damageTaken, int maxDurability, int minPercent) {
        if (maxDurability <= 0) return false;
        return usesLeft(damageTaken, maxDurability) <= floorUses(maxDurability, minPercent) + MARGIN_USES;
    }

    public static int percentLeft(int damageTaken, int maxDurability) {
        if (maxDurability <= 0) return 100;
        return (int) Math.floor(usesLeft(damageTaken, maxDurability) * 100.0 / maxDurability);
    }

    /** InventoryMenu slot id for an Inventory slot (hotbar 0..8 -> 36..44, main 9..35 unchanged). */
    public static int inventoryMenuSlot(int invSlot) {
        return invSlot < 9 ? 36 + invSlot : invSlot;
    }

    /** Slot id in an anvil/grindstone menu (3 station slots first) for an Inventory slot. */
    public static int stationMenuSlot(int invSlot) {
        return invSlot < 9 ? 30 + invSlot : invSlot - 6;
    }
}
