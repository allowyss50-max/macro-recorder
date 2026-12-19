package dev.buildingmod.macro.api.modules;

import dev.buildingmod.macro.api.action.MacroAction;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * W6 homes. Returns the steps to get from the player to target: either just a MoveTo, or
 * [home-teleport actions..., MoveTo]. A home is used only if one is within 100 blocks of the
 * player and it makes the route shorter. Also plans the way back.
 */
public interface RoutePlanner {
    List<MacroAction> plan(Minecraft mc, BlockPos target);
}
