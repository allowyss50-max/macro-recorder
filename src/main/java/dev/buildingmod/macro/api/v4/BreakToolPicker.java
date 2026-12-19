package dev.buildingmod.macro.api.v4;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

/**
 * v4 (worker "drill"): the server's special tools, set up per item by the player (name/lore/data text
 * + area size 1, 3 or 5 + instamine). Area tools (drills) break the cube around the mined block, so they
 * may only be held when that whole cube is safe to break.
 */
public interface BreakToolPicker {
    /**
     * Called by the executor before it starts breaking target (run may be null). If a special tool should
     * mine this block, put it in the hand (move it into the hotbar if needed, select it) and return true;
     * false = the executor uses its normal tool logic and then calls {@link #putAwayAreaTool}. Only use an
     * area tool when no block of its cube is protected (docs/SPEC.md "v4"). clearing = this break is part
     * of clearing the build area (blocks in run's box that are not already right may go).
     */
    boolean holdFor(Minecraft mc, BuildRun run, BlockPos target, boolean clearing);

    /** True for a configured tool that breaks more than one block. Normal tool pickers must skip these. */
    boolean isAreaTool(ItemStack stack);

    /** Biggest area size (1, 3 or 5) of the special tools in the inventory now; 1 if none. */
    int biggestAreaSize(Minecraft mc);

    /** If the hand holds an area tool, switch to another hotbar slot. Called after the normal tool logic. */
    void putAwayAreaTool(Minecraft mc);
}
