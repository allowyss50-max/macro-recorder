package dev.buildingmod.macro.safety;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/** Suffocating inside a block (gravel, sand...): mine it with the best usable tool until free. */
final class DigOut {
    private boolean active;
    private int prevSlot;
    private BlockPos target;

    boolean isActive() { return active; }

    /** @return null while fine or digging, otherwise a stop reason. Sets active while digging. */
    String tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (!p.isInWall()) { finish(mc); return null; }
        BlockPos eye = BlockPos.containing(p.getEyePosition());
        BlockPos pos = solid(mc, eye) ? eye : solid(mc, eye.above()) ? eye.above() : solid(mc, p.blockPosition()) ? p.blockPosition() : null;
        if (pos == null) { finish(mc); return null; }
        BlockState state = mc.level.getBlockState(pos);
        if (state.getDestroySpeed(mc.level, pos) < 0) {
            finish(mc);
            return "Stopped: suffocating in an unbreakable block at " + pos.toShortString();
        }
        if (!active) {
            active = true;
            prevSlot = p.getInventory().getSelectedSlot();
        }
        if (!pos.equals(target)) {
            target = pos;
            Hands.select(p, Hands.bestToolSlot(p, state));
        }
        Hands.mine(mc, pos, Direction.DOWN);
        return null;
    }

    void finish(Minecraft mc) {
        if (!active) return;
        active = false;
        target = null;
        if (mc.player != null) Hands.select(mc.player, prevSlot);
    }

    private static boolean solid(Minecraft mc, BlockPos pos) {
        BlockState s = mc.level.getBlockState(pos);
        return !s.isAir() && !s.getCollisionShape(mc.level, pos).isEmpty();
    }
}
