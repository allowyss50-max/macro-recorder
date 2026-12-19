package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.V3Services;
import net.minecraft.client.Minecraft;

/** Crafts one tool through the auto-craft module. */
final class CraftTask implements SubTask {
    private final String itemId;

    CraftTask(String itemId) {
        this.itemId = itemId;
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        if (V3Services.crafter == null) return TaskStatus.failed("Auto-craft module missing");
        return V3Services.crafter.craft(mc, itemId, 1);
    }
}
