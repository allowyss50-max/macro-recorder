package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;

/** V5. Auto-craft (Settings.autoCraft, default OFF). Uses inventory 2x2 or a crafting table nearby. */
public interface Crafter {
    boolean canCraft(Minecraft mc, String itemId, int count);
    /** Call each tick until DONE/FAILED. */
    TaskStatus craft(Minecraft mc, String itemId, int count);
}
