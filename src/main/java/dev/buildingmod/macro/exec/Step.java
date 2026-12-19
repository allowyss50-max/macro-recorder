package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.Placement;

/**
 * One action of the flattened run: which repetition and segment it belongs to, and the placement
 * that turns its relative positions into world positions. synthetic = inserted by the planner
 * (the walk to a segment's origin), not part of the recording. index = position of the action in its
 * segment's action list (the co-op claim key), -1 for synthetic and route steps.
 */
public record Step(int repetition, int segment, int index, MacroAction action, Placement placement, boolean synthetic) {}
