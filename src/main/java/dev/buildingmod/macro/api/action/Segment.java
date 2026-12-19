package dev.buildingmod.macro.api.action;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * A recording is split into segments at every teleport (Command with teleports=true).
 * recordedOrigin = absolute feet position where the segment started when it was recorded.
 * Every action's rel is relative to that origin. Each segment can be moved/rotated on its own.
 */
public record Segment(int index, BlockPos recordedOrigin, String dimension, List<MacroAction> actions) {}
