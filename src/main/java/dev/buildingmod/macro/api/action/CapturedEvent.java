package dev.buildingmod.macro.api.action;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Raw world event seen while recording (ABSOLUTE positions). Capture records these next to the
 * input frames; ActionExtractor turns frames + events into Segments.
 * type: PLACE, BREAK, USE_BLOCK, USE_ITEM, COMMAND, GUI_CLICK, TELEPORT, POSITION (every 10 ticks).
 * Unused fields are null / -1 / "".
 */
public record CapturedEvent(int tick, String type, BlockPos pos, Direction face, String id,
                            String text, int slot, int button) {}
