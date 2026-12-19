package dev.buildingmod.macro.api.modules;

import net.minecraft.client.Minecraft;

/** W7 inventory/resupply. */
public interface InventoryManager {
    /** Make sure itemId is in the hotbar and selected, resupplying (chest/shop) if needed. Call each tick until DONE/FAILED. */
    TaskStatus ensureSelected(Minecraft mc, String itemId, int needed);
    /** Best tool in inventory for breaking the block at the crosshair target; selects it. */
    void selectToolFor(Minecraft mc, String blockId);
    /**
     * Get `count` MORE of itemId from its sources (chest/shop/craft) even if some copies are already in the
     * inventory (e.g. worn tools, spares). Call each tick until DONE/FAILED. Default: unsupported.
     */
    default TaskStatus fetchMore(Minecraft mc, String itemId, int count) {
        return TaskStatus.failed("fetchMore not supported");
    }
    /** Count of itemId across the whole inventory. */
    int count(Minecraft mc, String itemId);
}
