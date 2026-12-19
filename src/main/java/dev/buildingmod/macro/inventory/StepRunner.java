package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.modules.Navigator;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Runs a short list of actions, one per tick: MoveTo (through the Navigator, ABSOLUTE positions as the
 * RoutePlanner returns them), Command (chat command), GuiClick (click in the open container screen),
 * RawInput (only as a wait: the home planner uses empty frames to give the server time).
 * Used for routes (incl. home teleports) and for replaying a recorded /shop purchase.
 */
final class StepRunner {
    private static final int SCREEN_TIMEOUT = 100;   // 5 s for a GUI to open
    private static final int CLICK_DELAY = 6;        // ticks between clicks / after a screen opens
    private static final int TELEPORT_TIMEOUT = 240; // 12 s (servers often have a /home warm-up)

    private final Deque<MacroAction> steps = new ArrayDeque<>();
    private final double finalRange;
    private MacroAction current;
    private int wait;
    private int timeout;
    private boolean started;
    private Vec3 teleportFrom;
    private int teleportWait;

    /** finalRange: how close the last MoveTo has to get (e.g. 2.5 to reach a chest). */
    StepRunner(List<MacroAction> actions, double finalRange) {
        steps.addAll(actions);
        this.finalRange = finalRange;
    }

    TaskStatus tick(Minecraft mc) {
        if (mc.player == null) return TaskStatus.failed("Not in a world");
        if (wait > 0) {
            wait--;
            return TaskStatus.RUNNING;
        }
        // after a teleporting command, stand still until the jump happens
        if (teleportFrom != null && current == null) {
            if (mc.player.position().distanceTo(teleportFrom) > 8) {
                teleportFrom = null;
                wait = 10; // let chunks arrive
            } else if (--teleportWait <= 0) {
                teleportFrom = null; // no jump (home very close, or the server refused): just walk on
            }
            return TaskStatus.RUNNING;
        }
        if (current == null) {
            current = steps.poll();
            started = false;
            walking = false;
            timeout = 0;
            if (current == null) return TaskStatus.DONE;
        }
        TaskStatus s = step(mc, current);
        if (s.state() == TaskStatus.State.DONE) current = null;
        return s.state() == TaskStatus.State.FAILED ? s : TaskStatus.RUNNING;
    }

    private TaskStatus step(Minecraft mc, MacroAction a) {
        switch (a) {
            case MacroAction.MoveTo m -> {
                Navigator nav = Services.navigator;
                double range = steps.isEmpty() ? finalRange : 1.5;
                Vec3 goal = Vec3.atBottomCenterOf(m.rel());
                // Already close enough (e.g. the staging chest is right next to the build): no trip needed.
                if (mc.player.position().distanceTo(goal) <= range) {
                    if (started && nav != null && nav.isActive()) nav.cancel();
                    stopWalking(mc);
                    return TaskStatus.DONE;
                }
                if (walking) return walk(mc, goal);
                if (nav == null) return TaskStatus.failed("Navigation module is not installed");
                if (!started) {
                    Containers.close(mc);
                    nav.goTo(m.rel(), range);
                    started = true;
                    return TaskStatus.RUNNING;
                }
                TaskStatus ns = nav.tick(mc);
                if (ns.state() == TaskStatus.State.FAILED) {
                    // No Baritone or no path: a short trip can still be walked in a straight line.
                    if (mc.player.position().distanceTo(goal) <= WALK_MAX) {
                        walking = true;
                        walkBest = Double.MAX_VALUE;
                        walkStuck = 0;
                        return TaskStatus.RUNNING;
                    }
                    return TaskStatus.failed("Can't reach " + fmt(m.rel()) + (ns.reason().isEmpty() ? "" : ": " + ns.reason()));
                }
                return ns.state() == TaskStatus.State.DONE ? TaskStatus.DONE : TaskStatus.RUNNING;
            }
            case MacroAction.Command c -> {
                String cmd = c.command().startsWith("/") ? c.command().substring(1) : c.command();
                mc.player.connection.sendCommand(cmd);
                if (c.teleports() && !(steps.peek() instanceof MacroAction.GuiClick)) armTeleport(mc);
                else if (c.teleports()) pendingTeleport = true;
                wait = CLICK_DELAY;
                return TaskStatus.DONE;
            }
            case MacroAction.GuiClick g -> {
                AbstractContainerMenu menu = Containers.openMenu(mc);
                boolean titleOk = g.title() == null || g.title().isEmpty()
                        || Containers.openTitle(mc).contains(BalanceParser.strip(g.title()));
                if (menu == null || !titleOk) {
                    if (++timeout > SCREEN_TIMEOUT) {
                        return TaskStatus.failed("Menu \"" + g.title() + "\" did not open");
                    }
                    started = false;
                    return TaskStatus.RUNNING;
                }
                if (!started) { // screen just appeared: give the server a moment to fill it
                    started = true;
                    wait = CLICK_DELAY;
                    return TaskStatus.RUNNING;
                }
                if (g.slot() < 0 || g.slot() >= menu.slots.size()) return TaskStatus.failed("Menu slot " + g.slot() + " doesn't exist");
                String expected = g.expectedItemId() == null ? "" : g.expectedItemId();
                if (!expected.isEmpty() && !expected.equals(InvUtil.id(menu.getSlot(g.slot()).getItem()))) {
                    if (++timeout > SCREEN_TIMEOUT) {
                        return TaskStatus.failed("Menu slot " + g.slot() + " no longer shows " + expected);
                    }
                    return TaskStatus.RUNNING;
                }
                ContainerInput input;
                try {
                    input = ContainerInput.valueOf(g.clickType() == null ? "PICKUP" : g.clickType());
                } catch (IllegalArgumentException e) {
                    input = ContainerInput.PICKUP;
                }
                Containers.click(mc, menu, g.slot(), g.button(), input);
                wait = CLICK_DELAY;
                if (pendingTeleport && !(steps.peek() instanceof MacroAction.GuiClick)) {
                    pendingTeleport = false;
                    armTeleport(mc);
                }
                return TaskStatus.DONE;
            }
            case MacroAction.RawInput r -> {
                // routes use RawInput only as "wait N ticks" (empty key arrays); never replay raw keys here
                wait = Math.max(0, r.frames().size() - 1);
                return TaskStatus.DONE;
            }
            default -> {
                return TaskStatus.failed("Route step not supported: " + a.getClass().getSimpleName());
            }
        }
    }

    private boolean pendingTeleport;

    private static final double WALK_MAX = 24;
    private boolean walking;
    private double walkBest;
    private int walkStuck;

    /** Straight-line walk towards goal; fails after 5 s without getting closer. */
    private TaskStatus walk(Minecraft mc, Vec3 goal) {
        Vec3 d = goal.subtract(mc.player.position());
        double dist = d.horizontalDistance();
        mc.player.setYRot((float) (Math.toDegrees(Math.atan2(-d.x, d.z))));
        mc.options.keyUp.setDown(true);
        mc.options.keyJump.setDown(mc.player.horizontalCollision);
        if (dist < walkBest - 0.05) {
            walkBest = dist;
            walkStuck = 0;
        } else if (++walkStuck > 100) {
            stopWalking(mc);
            walking = false;
            return TaskStatus.failed("Can't reach " + fmt(BlockPos.containing(goal)) + ": stuck walking there");
        }
        return TaskStatus.RUNNING;
    }

    private void stopWalking(Minecraft mc) {
        if (!walking) return;
        walking = false;
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    private void armTeleport(Minecraft mc) {
        teleportFrom = mc.player.position();
        teleportWait = TELEPORT_TIMEOUT;
    }

    void cancel() {
        if (walking) {
            walking = false;
            Minecraft mc = Minecraft.getInstance();
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
        }
        steps.clear();
        current = null;
        if (Services.navigator != null && Services.navigator.isActive()) Services.navigator.cancel();
    }

    static String fmt(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }
}
