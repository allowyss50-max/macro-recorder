package dev.buildingmod.macro.craft;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.Crafter;
import net.minecraft.client.Minecraft;

/** V5 auto-craft. Off unless Settings.autoCraft. One craft job at a time. */
public final class CrafterImpl implements Crafter {
    private CraftTask task;

    @Override
    public boolean canCraft(Minecraft mc, String itemId, int count) {
        if (!Settings.autoCraft || mc.player == null || itemId == null || itemId.isEmpty()) return false;
        itemId = BlockIds.baseId(itemId);
        CraftPlanner.Plan p = new CraftPlanner(Recipes.known(mc)).plan(itemId, Math.max(1, count), Recipes.inventory(mc));
        if (!p.ok()) return false;
        return !p.needsTable() || Tables.nearest(mc) != null;
    }

    @Override
    public TaskStatus craft(Minecraft mc, String itemId, int count) {
        if (!Settings.autoCraft) return TaskStatus.failed("Auto-craft is off");
        if (itemId == null || itemId.isEmpty()) return TaskStatus.failed("Nothing to craft");
        itemId = BlockIds.baseId(itemId);
        if (task != null && !task.itemId.equals(itemId)) cancel(mc);
        if (task == null) task = new CraftTask(itemId, count);
        TaskStatus s = task.tick(mc);
        if (s.state() != TaskStatus.State.RUNNING) task = null;
        return s;
    }

    void cancel(Minecraft mc) {
        if (task != null) task.cancel(mc);
        task = null;
    }

    boolean busy() {
        return task != null;
    }
}
