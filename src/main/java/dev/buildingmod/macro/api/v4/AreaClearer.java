package dev.buildingmod.macro.api.v4;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * v4 (worker "clear"): Settings.clearAreaFirst empties the build's box before building: every block in
 * the box that is not already the wanted block is broken (liquids, block entities such as chests and
 * unbreakable blocks stay). With a drill in the inventory the breaks are chosen with
 * {@link AreaMath#cover} so a 3x3x3/5x5x5 tool needs as few breaks as possible and never touches a block
 * outside the box.
 */
public interface AreaClearer {
    /**
     * Breaks to do, in order (top layer first). Empty = the box is clear. null = part of the box is not
     * loaded yet: the executor walks to the box centre and asks again.
     */
    List<BlockPos> plan(Minecraft mc, BuildRun run);
}
