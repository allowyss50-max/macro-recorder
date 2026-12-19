package dev.buildingmod.macro.craft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Finds and opens the nearest crafting table. */
final class Tables {
    private Tables() {}

    static final int RADIUS = 32;
    static final int HEIGHT = 12;

    private static BlockPos cached;
    private static long cachedAt = Long.MIN_VALUE;
    private static BlockPos cachedFrom;

    /** Nearest crafting table within RADIUS blocks (cached for 5 s), or null. */
    static BlockPos nearest(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        BlockPos me = mc.player.blockPosition();
        long now = mc.level.getGameTime();
        if (cachedFrom != null && now - cachedAt < 100 && cachedFrom.distSqr(me) < 64
                && (cached == null || mc.level.getBlockState(cached).is(Blocks.CRAFTING_TABLE))) {
            return cached;
        }
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int dy = -HEIGHT; dy <= HEIGHT; dy++) {
                    p.set(me.getX() + dx, me.getY() + dy, me.getZ() + dz);
                    double d = (double) dx * dx + dy * dy + dz * dz;
                    if (d >= bestD) continue;
                    if (mc.level.getBlockState(p).is(Blocks.CRAFTING_TABLE)) {
                        best = p.immutable();
                        bestD = d;
                    }
                }
            }
        }
        cached = best;
        cachedAt = now;
        cachedFrom = me;
        return best;
    }

    static void open(Minecraft mc, BlockPos pos) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 eye = p.getEyePosition();
        double dx = center.x - eye.x, dy = center.y - eye.y, dz = center.z - eye.z;
        p.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        Direction face;
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ay >= ax && ay >= az) face = dy < 0 ? Direction.UP : Direction.DOWN;
        else if (ax >= az) face = dx < 0 ? Direction.EAST : Direction.WEST;
        else face = dz < 0 ? Direction.SOUTH : Direction.NORTH;
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
    }
}
