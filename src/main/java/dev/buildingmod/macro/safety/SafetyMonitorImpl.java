package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.modules.SafetyMonitor;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.item.FallingBlockEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * W8 safety, run every tick before combat and the executor while a task runs.
 * Order: low health -> dig out of suffocation -> seal liquids / bridge -> auto-eat -> worn tool ->
 * external push -> stuck. While digging, sealing or eating, isHandling() is true and the executor waits.
 */
public final class SafetyMonitorImpl implements SafetyMonitor {
    static final Logger LOG = LoggerFactory.getLogger("macrorecorder/safety");
    /** Consecutive ticks off the path before it counts as a push (ignores one-tick jitter). */
    static final int PUSH_TICKS = 3;

    private final AutoEat eat = new AutoEat();
    private final DigOut dig = new DigOut();
    private final LiquidGuard liquids = new LiquidGuard();
    private final StuckTracker stuck = new StuckTracker();
    private int offPathTicks;
    private int handlingTicks;
    long lastTickAt = -10;
    long clientTicks;

    @Override
    public TaskStatus tick(Minecraft mc, ExpectedState expected) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { abort(mc); return TaskStatus.RUNNING; }
        if (lastTickAt < clientTicks - 1) resetTrackers(); // a new task (or a pause) started
        lastTickAt = clientTicks;

        if (Settings.disconnectBelowOneHeart && SafetyRules.healthTooLow(p.getHealth())) {
            abort(mc);
            LowHealthExit.leave(mc, p.getHealth());
            return TaskStatus.failed("Left the world: health below 1 heart");
        }
        // A screen is open: vanilla ignores our keys anyway, wait without counting time.
        if (!mc.mouseHandler.isMouseGrabbed()) { stuck.reset(); return TaskStatus.RUNNING; }

        if (isHandling()) {
            if (++handlingTicks > timeoutTicks()) {
                String what = dig.isActive() ? "digging out" : liquids.isActive() ? "sealing liquid" : "eating";
                return fail(mc, "Stopped: stuck while " + what + " for " + Settings.stuckTimeoutSeconds + " s");
            }
        } else {
            handlingTicks = 0;
        }

        String reason = dig.tick(mc);
        if (reason != null) return fail(mc, reason);
        if (dig.isActive()) return TaskStatus.RUNNING;

        reason = liquids.tick(mc, expected);
        if (reason != null) return fail(mc, reason);
        if (liquids.isActive()) return TaskStatus.RUNNING;

        boolean fighting = Services.combat != null && Services.combat.isHandling();
        if (eat.tick(mc, !fighting)) return TaskStatus.RUNNING;

        reason = ToolGuard.check(mc);
        if (reason != null) return fail(mc, reason);

        if (expected != null && !fighting && !navigating()) {
            double dist = Math.sqrt(p.distanceToSqr(expected.x(), expected.y(), expected.z()));
            if (expected.tolerance() > 0 && dist > expected.tolerance() && !p.isPassenger()) {
                if (++offPathTicks >= PUSH_TICKS) {
                    boolean falling = !mc.level.getEntitiesOfClass(FallingBlockEntity.class,
                            p.getBoundingBox().inflate(2.0)).isEmpty();
                    return fail(mc, SafetyRules.pushReason(p.isInLava(), p.isInWater(), falling,
                            p.hurtTime > 0, p.onGround(), dist));
                }
            } else {
                offPathTicks = 0;
            }
            int t = stuck.update(p.getX(), p.getY(), p.getZ(), expected.x(), expected.y(), expected.z());
            if (Settings.stuckTimeoutSeconds > 0 && t >= timeoutTicks()) {
                return fail(mc, "Stopped: stuck for " + Settings.stuckTimeoutSeconds + " s at "
                        + p.blockPosition().toShortString());
            }
        } else {
            offPathTicks = 0;
            stuck.reset();
        }
        return TaskStatus.RUNNING;
    }

    @Override
    public boolean isHandling() {
        return eat.isActive() || dig.isActive() || liquids.isActive();
    }

    private static boolean navigating() {
        return Services.navigator != null && Services.navigator.isActive();
    }

    private static int timeoutTicks() {
        return Math.max(1, Settings.stuckTimeoutSeconds) * 20;
    }

    private TaskStatus fail(Minecraft mc, String reason) {
        LOG.info(reason);
        abort(mc);
        return TaskStatus.failed(reason);
    }

    /** Release every key and slot we took over. Safe to call any time. */
    void abort(Minecraft mc) {
        eat.finish(mc);
        dig.finish(mc);
        liquids.finish(mc);
        if (mc.gameMode != null && mc.player != null && mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        resetTrackers();
    }

    private void resetTrackers() {
        offPathTicks = 0;
        handlingTicks = 0;
        stuck.reset();
    }

    /** END_CLIENT_TICK: if the executor stopped calling us mid-action, give control back. */
    void onEndTick(Minecraft mc) {
        clientTicks++;
        if (mc.player == null) { LowHealthExit.onNoPlayer(); return; }
        if (isHandling() && lastTickAt < clientTicks - 1) abort(mc);
    }
}
