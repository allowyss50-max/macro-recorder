package dev.buildingmod.macro.api.action;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

/**
 * Where a segment runs: origin (absolute) + rotation around the origin.
 * Default for a segment = its recordedOrigin with Rotation.NONE.
 * world = origin + rotate(rel). Helper below is the ONLY place that does this math.
 */
public record Placement(BlockPos origin, Rotation rotation) {
    public BlockPos toWorld(BlockPos rel) {
        return origin.offset(rel.rotate(rotation));
    }
}
