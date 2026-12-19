package dev.buildingmod.macro.api.action;

import dev.buildingmod.macro.api.Recording;

import java.util.List;

/**
 * Everything needed to run a macro: the raw recording, the understood segments, and the
 * per-segment placements chosen with the wand (same size as segments).
 */
public record MacroProgram(String name, Recording raw, List<Segment> segments, List<Placement> placements,
                           int repetitions) {}
