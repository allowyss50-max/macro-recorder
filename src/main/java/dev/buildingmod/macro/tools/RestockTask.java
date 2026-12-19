package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;

/** Gets one more of a tool from its item source (chest or /shop) through the inventory module, even if worn copies are carried. */
final class RestockTask implements SubTask {
    private final String itemId;

    RestockTask(String itemId) {
        this.itemId = itemId;
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        if (Services.inventory == null) return TaskStatus.failed("Inventory module missing");
        return Services.inventory.fetchMore(mc, itemId, 1);
    }
}
