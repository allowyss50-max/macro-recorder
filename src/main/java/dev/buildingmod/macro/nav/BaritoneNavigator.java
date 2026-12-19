package dev.buildingmod.macro.nav;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.event.events.PathEvent;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.modules.Navigator;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * {@link Navigator} backed by Baritone's custom goal process. Baritone mines obstacles (auto tool),
 * bridges gaps and places into liquids; this class adds arrival, retries, re-pathing after knockback
 * and a stuck timeout so the executor gets DONE or FAILED with a reason.
 */
final class BaritoneNavigator implements Navigator {
    static final int MAX_CALC_RETRIES = 3;
    /** Ticks between re-path attempts when Baritone went idle before we arrived. */
    static final int REPATH_COOLDOWN = 20;

    private final NavProgress progress = new NavProgress();
    private IBaritone baritone;
    private boolean listenerRegistered;
    private volatile boolean calcFailed;

    private BlockPos target;
    private double range;
    private boolean active;
    private long tick;
    private long lastRepathTick;

    private IBaritone baritone() {
        if (baritone == null) baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (!listenerRegistered && baritone != null) {
            baritone.getGameEventHandler().registerEventListener(new AbstractGameEventListener() {
                @Override public void onPathEvent(PathEvent event) {
                    if (active && (event == PathEvent.CALC_FAILED || event == PathEvent.NEXT_CALC_FAILED)) {
                        calcFailed = true;
                    }
                }
            });
            listenerRegistered = true;
        }
        return baritone;
    }

    private static Goal goalFor(BlockPos target, double range) {
        int r = (int) Math.ceil(range);
        return r <= 0 ? new GoalBlock(target) : new GoalNear(target, r);
    }

    @Override
    public void goTo(BlockPos target, double range) {
        BaritoneSetup.sync();
        this.target = target.immutable();
        this.range = Math.max(0, Math.ceil(range));
        this.calcFailed = false;
        long timeout = Math.max(1, Settings.stuckTimeoutSeconds) * 20L;
        progress.start(target.getX(), target.getY(), target.getZ(), this.range, tick, timeout, MAX_CALC_RETRIES);
        this.active = true;
        this.lastRepathTick = tick;
        baritone().getCustomGoalProcess().setGoalAndPath(goalFor(this.target, this.range));
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        tick++;
        if (!active) return TaskStatus.DONE;
        if (mc.player == null || mc.level == null) {
            cancel();
            return TaskStatus.failed("Navigation stopped: not in a world");
        }
        BaritoneSetup.sync();
        BlockPos p = mc.player.blockPosition();

        switch (progress.update(p.getX(), p.getY(), p.getZ(), tick)) {
            case ARRIVED -> {
                stopBaritone();
                active = false;
                return TaskStatus.DONE;
            }
            case STUCK -> {
                cancel();
                return TaskStatus.failed("Stuck for " + Settings.stuckTimeoutSeconds + "s going to " + progress.targetText());
            }
            case RUNNING -> { }
        }

        IBaritone b = baritone();
        if (calcFailed) {
            calcFailed = false;
            if (!progress.onCalcFailed()) {
                cancel();
                return TaskStatus.failed("No path to " + progress.targetText());
            }
            repath(b);
        } else if (!b.getCustomGoalProcess().isActive() && !b.getPathingBehavior().isPathing()
                && tick - lastRepathTick >= REPATH_COOLDOWN) {
            // Baritone gave up or finished somewhere else (knocked off course, goal reached by its own rule
            // but not ours): path again towards the same target.
            repath(b);
        }
        return TaskStatus.RUNNING;
    }

    private void repath(IBaritone b) {
        lastRepathTick = tick;
        b.getCustomGoalProcess().setGoalAndPath(goalFor(target, range));
    }

    private void stopBaritone() {
        if (baritone != null) baritone.getPathingBehavior().cancelEverything();
    }

    @Override
    public void cancel() {
        boolean was = active;
        active = false;
        calcFailed = false;
        if (was) stopBaritone();
    }

    @Override
    public boolean isActive() { return active; }
}
