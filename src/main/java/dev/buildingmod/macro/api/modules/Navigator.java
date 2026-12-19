package dev.buildingmod.macro.api.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** W5 navigation (Baritone). Visuals off unless the setting says otherwise. Mines/bridges as needed. */
public interface Navigator {
    /** Start going to within `range` blocks of target (absolute). Replaces any current goal. */
    void goTo(BlockPos target, double range);
    /** Call every tick while navigating. */
    TaskStatus tick(Minecraft mc);
    void cancel();
    boolean isActive();
}
