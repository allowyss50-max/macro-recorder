package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;

/** V6. Tool upkeep (Settings.toolUpkeep, default ON): keep a usable tool of each needed kind,
 *  swap before it breaks, restock/craft/repair replacements. */
public interface ToolKeeper {
    /** Ensure a usable tool for breaking blockId is selected. Call each tick until DONE/FAILED. */
    TaskStatus ensureTool(Minecraft mc, String blockId);
    /** Periodic upkeep between actions (cheap when nothing to do). */
    void tick(Minecraft mc);
}
