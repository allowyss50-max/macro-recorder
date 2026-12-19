package dev.buildingmod.macro.nav;

import dev.buildingmod.macro.api.modules.Navigator;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Used when Baritone is not installed: walks in a straight line (jumping over single blocks), which is
 * enough for short trips on open ground such as a chest a few blocks away. When it stops getting
 * closer it fails with a clear reason that says Baritone is missing, instead of crashing.
 */
final class MissingNavigator implements Navigator {
    static final String REASON = "Baritone is not installed (put baritone-api-fabric-1.20.0.jar in mods)";
    /** No progress for this long = give up. */
    private static final int NO_PROGRESS_TICKS = 60;

    private BlockPos target;
    private double range;
    private double best;
    private int sinceBest;
    private boolean walking;

    @Override
    public void goTo(BlockPos target, double range) {
        this.target = target;
        this.range = Math.max(0.5, range);
        this.best = Double.MAX_VALUE;
        this.sinceBest = 0;
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        if (target == null) return TaskStatus.DONE;
        LocalPlayer p = mc.player;
        if (p == null) {
            cancel();
            return TaskStatus.failed("Not in a world");
        }
        Vec3 goal = Vec3.atBottomCenterOf(target);
        Vec3 d = goal.subtract(p.position());
        double dist = d.length();
        if (dist <= range) {
            cancel();
            return TaskStatus.DONE;
        }
        if (dist < best - 0.05) {
            best = dist;
            sinceBest = 0;
        } else if (++sinceBest > NO_PROGRESS_TICKS) {
            cancel();
            return TaskStatus.failed("can't walk there in a straight line, and " + REASON);
        }
        p.setYRot((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0));
        mc.options.keyUp.setDown(true);
        mc.options.keyJump.setDown(p.horizontalCollision || (d.y > 0.5 && p.onGround()));
        walking = true;
        return TaskStatus.RUNNING;
    }

    @Override
    public void cancel() {
        target = null;
        if (walking) {
            Minecraft mc = Minecraft.getInstance();
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
            walking = false;
        }
    }

    @Override
    public boolean isActive() {
        return target != null;
    }
}
