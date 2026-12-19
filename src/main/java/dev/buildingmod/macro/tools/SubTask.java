package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;

/** One multi-tick step of tool upkeep (restock, craft, mend, combine). */
interface SubTask {
    TaskStatus tick(Minecraft mc);

    /** Undo anything half-done (swap items back, close screens). */
    default void cancel(Minecraft mc) {}
}
