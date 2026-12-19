package dev.buildingmod.macro.api.action;

import dev.buildingmod.macro.api.Frame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.List;

/**
 * One understood step of a recording. Positions are RELATIVE to the segment origin
 * (see {@link Segment}), in the segment's own unrotated frame. Item/block ids are registry ids
 * like "minecraft:cobblestone". Frozen contract: add new record types, never change existing ones.
 */
public sealed interface MacroAction {
    /** Tick in the raw recording this action came from (for HUD/progress and raw fallback). */
    int tick();

    /** Walk/stand at rel (feet block). Navigator decides how. */
    record MoveTo(int tick, BlockPos rel) implements MacroAction {}

    /** Place blockId against the face of the neighbour so it ends up at rel. */
    record PlaceBlock(int tick, BlockPos rel, String blockId, Direction face) implements MacroAction {}

    /** Break the block at rel (expected blockId, may be "*" for any). */
    record BreakBlock(int tick, BlockPos rel, String blockId) implements MacroAction {}

    /** Right-click a block at rel (doors, buttons, chests, levers…) with the given item or "" for empty hand. */
    record UseOnBlock(int tick, BlockPos rel, Direction face, String itemId) implements MacroAction {}

    /** Use the held item in the air (eat, throw, bucket…). */
    record UseItem(int tick, String itemId) implements MacroAction {}

    /** Chat command without the leading slash. teleports=true if the player moved > 8 blocks right after. */
    record Command(int tick, String command, boolean teleports) implements MacroAction {}

    /** Click in an open container/GUI. title = screen title text at record time. */
    record GuiClick(int tick, String title, int slot, int button, String clickType, String expectedItemId)
            implements MacroAction {}

    /** Anything not understood: replay these raw frames as-is. */
    record RawInput(int tick, List<Frame> frames) implements MacroAction {}
}
