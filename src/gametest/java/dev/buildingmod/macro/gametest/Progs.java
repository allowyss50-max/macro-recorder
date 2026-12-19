package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.List;

/** Small hand-made programs for the refill, tool, safety and home checks (parts E, F, G, I). */
final class Progs {
    private Progs() {}

    /** One segment recorded at origin and placed there. Positions in the actions are relative to it. */
    static MacroProgram at(String name, BlockPos origin, List<MacroAction> actions) {
        return placed(name, origin, origin, actions);
    }

    /** One segment recorded at recordedOrigin, placed at placedOrigin (e.g. far away). */
    static MacroProgram placed(String name, BlockPos recordedOrigin, BlockPos placedOrigin, List<MacroAction> actions) {
        Segment s = new Segment(0, recordedOrigin, "", List.copyOf(actions));
        return new MacroProgram(name, null, List.of(s), List.of(new Placement(placedOrigin, Rotation.NONE)), 1);
    }

    /** Places blockId on top of the block below rel. */
    static MacroAction place(int x, int y, int z, String blockId) {
        return new MacroAction.PlaceBlock(0, new BlockPos(x, y, z), blockId, Direction.UP);
    }

    static MacroAction breakAt(int x, int y, int z, String blockId) {
        return new MacroAction.BreakBlock(0, new BlockPos(x, y, z), blockId);
    }
}
