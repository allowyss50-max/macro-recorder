package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.TrackedKeys;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.api.modules.InventoryManager;
import dev.buildingmod.macro.api.modules.Navigator;
import dev.buildingmod.macro.api.modules.SafetyMonitor;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.Coop;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.api.v4.BuildChecker;
import dev.buildingmod.macro.api.v4.BuildReport;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.playback.CameraDriver;
import dev.buildingmod.macro.reconnect.ReconnectEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.resources.Identifier;
import dev.buildingmod.macro.api.action.BlockIds;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * W2: runs a {@link MacroProgram} segment by segment, each through its wand placement, for the
 * configured number of repetitions.
 *
 * Every tick: safety -> combat -> (if neither is handling something) one step of the current action.
 * The executor remembers an "anchor": where the player should be standing. If the player ends up more
 * than {@link #OFF_COURSE} blocks from it (knocked back, pushed, fell), it walks back there through the
 * navigator before the next action, then continues.
 *
 * Every other module is optional: without a navigator it walks in a straight line, without the
 * inventory manager it only picks items already in the hotbar.
 */
public class ActionExecutor implements Executor {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    /** Blocks from the anchor before the executor walks back. */
    static final double OFF_COURSE = 3.0;
    /** Drift the safety monitor may treat as an external push while standing still. */
    static final double SAFETY_TOLERANCE = 8.0;
    private static final double ARRIVE_RANGE = 0.8;
    /**
     * Walk to the start of a fix program: only near it. Its origin is the first wrong block, often a hole in a
     * wall or floor nobody can stand in; each PlaceBlock walks into reach by itself.
     */
    private static final double FIX_START_RANGE = 3.0;
    private static final int TELEPORT_TIMEOUT = 200;
    private static final int GUI_TIMEOUT = 100;
    private static final int PLACE_ATTEMPTS = 5;
    private static final int BREAK_TIMEOUT = 20 * 20;
    /** Only ask the route planner (homes) for walks longer than this. */
    private static final double ROUTE_MIN_DISTANCE = 32;
    /** Placement for route-planner steps, whose positions are already absolute. */
    private static final Placement ABSOLUTE = new Placement(BlockPos.ZERO, Rotation.NONE);

    private MacroProgram program;
    /** Shift for placing against chests/doors and for steps recorded while sneaking (sneak thread). */
    private final dev.buildingmod.macro.sneak.SneakControl sneak = new dev.buildingmod.macro.sneak.SneakControl();
    private List<Step> steps = List.of();
    /** Co-op: shared steps skipped because a team-mate did or owned them; re-checked at the end of the repetition. */
    private final List<Step> coopSkipped = new ArrayList<>();
    private int stepIndex;
    private int rep;
    private int reps;
    private boolean loop;
    private boolean running;
    private boolean paused;
    private String lastStopReason = "";
    private long elapsedTicks;
    private Vec3 anchor;
    private String notice = "";
    /** Dry-run result of the last start ("" = nothing missing or no material planner). */
    private String startWarning = "";
    /** Counts starts (including ones taken from the queue) so the HUD can announce each new program. */
    private int programsStarted;
    private boolean pausedForReconnect;
    private int noPlayerTicks;
    /** Ticks without a player before stopping, unless the reconnect module starts recovering. */
    private static final int NO_PLAYER_GRACE = 60;

    // State of the current step, reset by beginStep().
    private int phase;
    private int stepTicks;
    private int attempts;
    private boolean navStarted;
    private double walkBest;
    private int walkSinceBest;
    private int rawIndex;
    private Vec3 teleportFrom;
    private boolean returning;
    /** Timeline mode: pushed off the recorded path, walking back before the next frame. */
    private boolean pathBack;
    /** Walking back: the navigator got us next to the spot; now the last bit in a straight line. */
    private boolean pathBackFine;
    private final OffPath offPath = new OffPath();
    private boolean walkFallback;
    /** The inventory module is fetching/buying an item (ensureSelected returned RUNNING). */
    private boolean resupplying;
    /** Block id being broken by the current step (for the blockBroken event). */
    private String breakingId = "";

    // v4: what the original program wants where, area clearing, end-of-build check and fix passes.
    private static final int MAX_FIX_PASSES = 2;
    private static final int MAX_CLEAR_PASSES = 3;
    private static final int CLEAR_WAIT_TICKS = 20 * 60;
    /** Before re-checking the box after a pass: at least this long, longer while sand/gravel still falls. */
    private static final int CLEAR_SETTLE_MIN = 6, CLEAR_SETTLE_MAX = 20 * 5;
    private BuildRun buildRun;
    private boolean clearPending;
    private int clearPass;
    /** Steps [.., clearEndsAt) are clearing breaks; -1 = none planned. */
    private int clearEndsAt = -1;
    private int clearWaitTicks;
    private int clearSettleTicks;
    private int fixPass;
    private int wrongAtFirstCheck;
    /** This run replays the recording frame by frame (Timeline) instead of the step plan. */
    private boolean timeline;
    /** Recorded place/break/use steps never run earlier than in the recording (semantic mode). */
    private final BlockClicks.Clock clickClock = new BlockClicks.Clock();
    /** Blocks a drill just broke server-side, not yet gone on the client. */
    private final BlockClicks.AreaWait areaWait = new BlockClicks.AreaWait();
    /**
     * Ticks to wait before the run ends after a click finished on the client's prediction: the server
     * gets the last packet (and could still undo it) before the end check and the "done" listeners run.
     */
    private int settleTicks;
    /**
     * Blocks placed on the client's prediction in the last few steps. If the server refuses one (its hand
     * was out of sync for a tick after a hotbar refill, lag…), the client takes the block away again a tick
     * later: then that step is done again right away, instead of waiting for the end check's fix pass.
     */
    private final List<Recent> recent = new ArrayList<>();
    private static final int RECHECK_STEPS = 6;

    private static final class Recent {
        final Step step;
        final BlockPos target;
        final String base;
        int left = RECHECK_STEPS;

        Recent(Step step, BlockPos target, String base) {
            this.step = step;
            this.target = target;
            this.base = base;
        }
    }

    // ------------------------------------------------------------------ Executor

    @Override
    public void start(Minecraft mc, MacroProgram program) {
        begin(mc, program, RunListener.Start.NEW);
    }

    @Override
    public void startAt(Minecraft mc, MacroProgram program, int rep, int segment, int index, boolean clearing) {
        if (!begin(mc, program, RunListener.Start.RESUMED)) return;
        this.rep = Math.max(0, Math.min(rep, reps == Integer.MAX_VALUE ? rep : reps - 1));
        this.steps = steps(this.rep);
        int at = steps.size();
        for (int k = 0; k < steps.size(); k++) {
            Step s = steps.get(k);
            if (s.segment() > segment || (s.segment() == segment && s.index() >= index)) {
                at = k;
                break;
            }
        }
        this.stepIndex = at;
        this.clearPending = clearing && V4Services.clearer != null && buildRun != null && buildRun.isBuild();
        beginStep();
        coopNewRound(this.rep);
        LOG.info("Executor: resumed '{}' at repetition {}, segment {}, action {}", program.name(), this.rep + 1, segment, index);
    }

    /** Starts a program. FIX_PASS keeps the run's BuildRun, fix counter and stats. False if nothing to run. */
    private boolean begin(Minecraft mc, MacroProgram program, RunListener.Start how) {
        if (running) stop(mc, "Restarted");
        lastStopReason = "";
        if (program == null || program.segments() == null || program.segments().isEmpty()) {
            lastStopReason = "Nothing to run (the recording has no steps)";
            return false;
        }
        this.program = program;
        if (how != RunListener.Start.FIX_PASS) {
            this.buildRun = BuildRun.of(program);
            this.fixPass = 0;
            this.wrongAtFirstCheck = 0;
            // Never for a fix program ("Check my build" -> Fix them): its box holds only the wrong blocks,
            // so clearing it would break the right blocks of the build around them.
            this.clearPending = how == RunListener.Start.NEW && Settings.clearAreaFirst && buildRun.isBuild()
                    && V4Services.clearer != null && !BuildChecker.isFixProgram(program);
        } else {
            this.clearPending = false;
        }
        this.clearPass = 0;
        this.clearEndsAt = -1;
        this.clearWaitTicks = 0;
        this.reps = how == RunListener.Start.FIX_PASS ? 1 : Plan.repetitions(program, Settings.repetitions, loop);
        this.rep = 0;
        // Only a fresh start replays frames: frames can't start halfway (a resumed run would replay a whole
        // chunk from a different spot and place blocks twice), the semantic plan skips what is already built.
        this.timeline = how == RunListener.Start.NEW && Settings.timelineReplay && !coopActive()
                && Timeline.eligible(program, freshSegments(program))
                && !Timeline.breaksNeedSurvivalMining(program, mc.player != null && mc.player.isCreative());
        this.steps = steps(0);
        if (timeline) dev.buildingmod.macro.playback.TimelineHooks.start(mc, program.raw());
        clickClock.reset();
        areaWait.clear();
        settleTicks = 0;
        recent.clear();
        coopSkipped.clear();
        this.stepIndex = 0;
        this.elapsedTicks = 0;
        this.anchor = mc.player == null ? null : mc.player.position();
        this.paused = false;
        this.running = true;
        this.programsStarted++;
        this.startWarning = dryRun(mc, program);
        beginStep();
        LOG.info("Executor: running '{}' ({} steps x {} reps)", program.name(), steps.size(),
                reps == Integer.MAX_VALUE ? "inf" : reps);
        BuildRun run = buildRun;
        fire(l -> l.started(mc, program, run, how));
        return true;
    }

    /** Timeline mode (exact frame replay) or the semantic plan, for repetition r. */
    private List<Step> steps(int r) {
        return timeline ? Timeline.repetition(program, r) : Plan.repetition(program, r);
    }

    /** What the extractor makes of the program's recording now (null if it can't). */
    private static List<dev.buildingmod.macro.api.action.Segment> freshSegments(MacroProgram p) {
        if (Services.extractor == null || p.raw() == null || p.raw().isEmpty()) return null;
        try {
            MacroProgram fresh = Services.extractor.programFor(p.raw());
            return fresh == null ? null : fresh.segments();
        } catch (RuntimeException e) {
            LOG.warn("Timeline check failed; using the step plan", e);
            return null;
        }
    }

    /** True while the run replays the recording frame by frame (see {@link Timeline}). */
    public boolean isTimeline() { return running && timeline; }

    /** A screen the player opened themselves (not a chest/shop the run is using). */
    static boolean playerScreenOpen(Minecraft mc) {
        net.minecraft.client.gui.screens.Screen screen = mc.gui.screen();
        if (screen == null) return false;
        if (screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
                || screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen) return true;
        return !(screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>);
    }

    /** Tells every v4 listener; a broken listener is logged, never stops the run. */
    private static void fire(java.util.function.Consumer<RunListener> event) {
        for (RunListener l : V4Services.listeners) {
            try {
                event.accept(l);
            } catch (RuntimeException | LinkageError e) {
                LOG.warn("Run listener {} failed", l.getClass().getSimpleName(), e);
            }
        }
    }

    @Override
    public void tick(Minecraft mc) {
        sneak.beginTick();
        try {
            tickSteps(mc);
        } finally {
            sneak.apply(mc); // after the step: hold shift if it asked, else let go of ours
        }
    }

    private void tickSteps(Minecraft mc) {
        if (!running) return;
        // Auto-reconnect: stay paused (never stop) while it recovers, resume when it says so.
        if (ReconnectEvents.isRecovering()) {
            if (!paused) {
                pause();
                pausedForReconnect = true;
            }
            noPlayerTicks = 0;
            return;
        }
        if (pausedForReconnect) {
            pausedForReconnect = false;
            if (ReconnectEvents.consumeResume()) {
                resume();
            } else {
                // Recovery ended without a rejoin (gave up, or the player cancelled the countdown).
                stop(mc, "Disconnected and could not reconnect");
                return;
            }
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) {
            // Give the reconnect module a moment to notice the disconnect before giving up.
            if (++noPlayerTicks > NO_PLAYER_GRACE) stop(mc, "Left the world");
            return;
        }
        noPlayerTicks = 0;
        if (paused) return;
        // Singleplayer pause menu: the world is frozen, so nothing would progress and every
        // timeout (stuck, break, teleport, GUI) would fire. Wait without counting time.
        if (mc.isPaused()) return;
        // The player opened their inventory, chat, a menu…: wait until it is closed (chests and other
        // containers are left alone, the run opens those itself).
        if (playerScreenOpen(mc)) {
            if (navStarted) cancelNav();
            releaseInputs(mc);
            return;
        }
        elapsedTicks++;

        SafetyMonitor safety = Services.safety;
        if (safety != null) {
            TaskStatus s = safety.tick(mc, expected(player));
            if (s.state() == TaskStatus.State.FAILED) {
                stop(mc, s.reason());
                return;
            }
        }
        if (Services.combat != null) Services.combat.tick(mc);
        if ((safety != null && safety.isHandling()) || (Services.combat != null && Services.combat.isHandling())) {
            // Someone else has the controls; restart our step's movement afterwards.
            if (navStarted) cancelNav();
            return;
        }

        // v4: clear the build area first (and re-check it after each pass of breaks).
        if (clearEndsAt >= 0 && stepIndex >= clearEndsAt) {
            clearEndsAt = -1;
            clearSettleTicks = 0;
            if (clearPass < MAX_CLEAR_PASSES) clearPending = true;
        }
        if (clearPending) {
            TaskStatus c = clearTick(mc, player);
            if (c.state() == TaskStatus.State.FAILED) stop(mc, c.reason());
            return;
        }

        if (stepTicks == 0 && !recent.isEmpty()) redoRefusedPlacement(mc);
        if (stepIndex >= steps.size() && coopLeftovers()) return;
        if (stepIndex >= steps.size() && rep + 1 >= reps && settleTicks > 0) {
            settleTicks--; // let the server catch up with the last click before the end check
            return;
        }
        if (stepIndex >= steps.size()) {
            coopSkipped.clear();
            rep++;
            if (rep >= reps) {
                finish(mc);
                return;
            }
            steps = steps(rep);
            clickClock.reset();
            stepIndex = 0;
            beginStep();
            coopNewRound(rep);
        }

        Step step = steps.get(stepIndex);
        // Co-op: team-mates' steps are skipped in the same tick (up to COOP_SKIPS_PER_TICK), never one idle tick each.
        int[] coopNext = null;
        for (int skips = 0; stepTicks == 0 && coopActive() && step.index() >= 0 && Plan.isClaimable(step.action()); ) {
            if (skips == 0) coopNext = coopNext();
            step = coopReorder(step, coopNext);
            Gate gate = coopGate(step);
            if (gate == Gate.SKIP) { // another member did it or owns it
                coopSkipped.add(step);
                stepIndex++;
                beginStep();
                if (++skips >= COOP_SKIPS_PER_TICK || stepIndex >= steps.size()) return;
                step = steps.get(stepIndex);
                continue;
            }
            if (gate == Gate.WAIT) { // ours, but a support or a nearby member blocks it: retry next tick
                notice = "Waiting for your team-mate";
                return;
            }
            if (gate == Gate.PENDING) return; // the leader's answer comes next tick; the game never waits for it
            notice = "";
            break;
        }
        // Keep the recording's rhythm: a recorded click is never done before its moment.
        if (stepTicks == 0 && clickTooEarly(step)) return;
        TaskStatus status;
        try {
            status = run(mc, player, step);
        } catch (RuntimeException e) {
            LOG.error("Executor step failed", e);
            status = TaskStatus.failed("Something went wrong at step " + describe(step.action()) + ": " + e.getMessage());
        }
        stepTicks++;
        if (status.state() == TaskStatus.State.FAILED && isClearStep()) {
            // One block that won't break never stops the build: skip it (the next clear pass may get it).
            LOG.info("Clearing: skipped a block ({})", status.reason());
            if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
            status = TaskStatus.DONE;
        }
        if (status.state() == TaskStatus.State.FAILED) {
            stop(mc, status.reason());
        } else if (status.state() == TaskStatus.State.DONE) {
            releaseInputs(mc);
            Step doneStep = step;
            int doneRep = rep;
            fire(l -> l.stepDone(mc, doneRep, doneStep.segment(), doneStep.index(), doneStep.action()));
            coopDone(step);
            toolUpkeep(mc);
            stepIndex++;
            beginStep();
        }
    }

    private enum Gate { DO, SKIP, WAIT, PENDING }

    /** Enough to pass a whole team-mate's share of a segment in a tick or two, small enough to stay cheap. */
    private static final int COOP_SKIPS_PER_TICK = 256;

    /**
     * End of a repetition in co-op: steps we skipped for a team-mate may still be open (the team-mate left,
     * crashed or is slow). Open ones that are ours now (the leader re-planned) are added back; while
     * team-mates still own open ones we wait, so the run only ends when the whole build is done. Without
     * co-op any more, everything skipped is done locally (placing a block that is already there is a no-op).
     * True = not finished yet.
     */
    private boolean coopLeftovers() {
        if (coopSkipped.isEmpty()) return false;
        if (!coopActive()) {
            steps = new ArrayList<>(steps);
            steps.addAll(coopSkipped);
            coopSkipped.clear();
            beginStep();
            return true;
        }
        if (elapsedTicks % 4 != 0) return true;
        dev.buildingmod.macro.coop.plan.CoopService coop = dev.buildingmod.macro.coop.plan.CoopService.INSTANCE;
        List<Step> mine = new ArrayList<>();
        int open = 0;
        for (java.util.Iterator<Step> it = coopSkipped.iterator(); it.hasNext(); ) {
            Step st = it.next();
            if (coop.isDone(st.segment(), st.index())) {
                it.remove();
            } else if (!coop.handledByOther(st.segment(), st.index())) {
                mine.add(st);
                it.remove();
            } else {
                open++;
            }
        }
        if (!mine.isEmpty()) {
            steps = new ArrayList<>(steps);
            steps.addAll(mine);
            notice = "Finishing a team-mate's part";
            beginStep();
            return true;
        }
        if (open > 0) {
            notice = "Waiting for team-mates: " + open + " left";
            return true;
        }
        notice = "";
        return false;
    }

    /** Co-op: every member starts a new claim round per repetition (idempotent; round 0 = the base run). */
    private static void coopNewRound(int round) {
        if (!coopActive()) return;
        try {
            dev.buildingmod.macro.coop.plan.CoopService.INSTANCE.newRound(round);
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("Co-op newRound({}) failed", round, e);
        }
    }

    /** Co-op member that is not the leader: the leader does the end-of-build check for everyone. */
    private static boolean coopFollower() {
        try {
            return coopActive() && !V3Services.coop.isLeader();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isClearStep() {
        return clearEndsAt >= 0 && stepIndex < clearEndsAt;
    }

    /**
     * Plans one pass of clearing breaks and puts them in front of the remaining steps. Walks to the box
     * first when part of it is not loaded. Gives up clearing (and builds anyway) after a minute of waiting.
     */
    private TaskStatus clearTick(Minecraft mc, LocalPlayer player) {
        if (clearPass > 0 && clearSettleTicks < CLEAR_SETTLE_MAX
                && (clearSettleTicks < CLEAR_SETTLE_MIN || blocksFalling(mc))) {
            // Sand/gravel loosened by the last breaks only starts to fall a few ticks later: plan the next
            // pass once it has landed, or it is missed and ends up inside the build (A5).
            clearSettleTicks++;
            notice = "Waiting for falling blocks to land";
            return TaskStatus.RUNNING;
        }
        List<BlockPos> plan;
        try {
            plan = V4Services.clearer == null ? List.of() : V4Services.clearer.plan(mc, buildRun);
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("Area clearing failed; building without it", e);
            plan = List.of();
        }
        if (plan == null) {
            notice = "Walking to the build area to clear it";
            BlockPos centre = new BlockPos((buildRun.minX + buildRun.maxX) / 2, buildRun.minY, (buildRun.minZ + buildRun.maxZ) / 2);
            TaskStatus w = navigate(mc, player, centre, 16);
            if (w.state() == TaskStatus.State.FAILED) LOG.info("Walk to the build area: {}", w.reason());
            // The minute of waiting only counts once there is no more walking to do (arrived, or no way
            // there): a far build can take several minutes to reach, and it must still be cleared (A4).
            if (w.state() == TaskStatus.State.RUNNING || ++clearWaitTicks <= CLEAR_WAIT_TICKS) return TaskStatus.RUNNING;
            if (navStarted) cancelNav();
            chat(mc, "§e[Macro] Could not see the whole build area to clear it. Building without clearing.");
            plan = List.of();
        }
        if (navStarted) cancelNav();
        stopWalking(mc);
        clearPending = false;
        clearWaitTicks = 0;
        if (plan.isEmpty()) {
            beginStep();
            return TaskStatus.RUNNING;
        }
        clearPass++;
        int pass = clearPass, n = plan.size();
        fire(l -> l.clearing(mc, n, pass));
        int seg = stepIndex < steps.size() ? steps.get(stepIndex).segment() : 0;
        List<Step> clearSteps = new java.util.ArrayList<>(n);
        for (BlockPos p : plan) clearSteps.add(new Step(rep, seg, -1, new MacroAction.BreakBlock(0, p.immutable(), "*"), ABSOLUTE, false));
        steps.addAll(stepIndex, clearSteps);
        clearEndsAt = stepIndex + n;
        beginStep();
        return TaskStatus.RUNNING;
    }

    /** Sand, gravel... falling in or above the build box. */
    private boolean blocksFalling(Minecraft mc) {
        if (mc.level == null || buildRun == null || !buildRun.isBuild()) return false;
        AABB box = new AABB(buildRun.minX - 1, buildRun.minY - 1, buildRun.minZ - 1,
                buildRun.maxX + 2, buildRun.maxY + 33, buildRun.maxZ + 2);
        return !mc.level.getEntitiesOfClass(FallingBlockEntity.class, box).isEmpty();
    }

    private static boolean coopActive() {
        try {
            return V3Services.coop != null && V3Services.coop.isActive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * V9 contract: handledByOther -> skip; claim -> do it (then markDone); neither -> ours but not
     * possible yet (support missing, member within 3 blocks): wait and retry.
     */
    private static Gate coopGate(Step step) {
        Coop coop = V3Services.coop;
        try {
            if (coop.handledByOther(step.segment(), step.index())) return Gate.SKIP;
            Boolean mine = coop.claimNow(step.segment(), step.index());
            return mine == null ? Gate.PENDING : mine ? Gate.DO : Gate.WAIT;
        } catch (RuntimeException e) {
            LOG.warn("Co-op claim failed; doing the action locally", e);
            return Gate.DO;
        }
    }

    /**
     * Follow this member's optimal order (CoopService.next()) instead of program order: if the next job
     * is a later step of the same segment, move it to the current position. Personal actions keep their place.
     */
    private static int[] coopNext() {
        try {
            return dev.buildingmod.macro.coop.plan.CoopService.INSTANCE.nextReady();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private Step coopReorder(Step step, int[] next) {
        if (next == null || next[0] != step.segment() || next[1] == step.index()) return step;
        for (int k = stepIndex + 1; k < steps.size() && steps.get(k).segment() == step.segment(); k++) {
            Step s = steps.get(k);
            if (s.index() == next[1] && Plan.isClaimable(s.action())) {
                steps.remove(k);
                steps.add(stepIndex, s);
                return s;
            }
        }
        return step;
    }

    private static void coopDone(Step step) {
        Coop coop = V3Services.coop;
        if (coop == null || step.index() < 0 || !Plan.isClaimable(step.action())) return;
        try {
            if (coop.isActive()) coop.markDone(step.segment(), step.index());
        } catch (RuntimeException e) {
            LOG.warn("Co-op markDone failed", e);
        }
    }

    /** Tool upkeep between actions (cheap when nothing to do). */
    private static void toolUpkeep(Minecraft mc) {
        if (V3Services.tools == null) return;
        try {
            V3Services.tools.tick(mc);
        } catch (RuntimeException e) {
            LOG.warn("Tool upkeep failed", e);
        }
    }

    @Override
    public void pause() {
        if (!running) return;
        paused = true;
        Minecraft mc = Minecraft.getInstance();
        cancelNav();
        releaseInputs(mc);
        sneak.release(mc);
        beginStep(); // redo the interrupted step from the start on resume
    }

    @Override
    public void resume() {
        paused = false;
    }

    @Override
    public void stop(Minecraft mc, String reason) {
        if (!running) return;
        halt(mc, reason);
        String why = lastStopReason.isEmpty() ? "Stopped" : lastStopReason;
        fire(l -> l.stopped(mc, why));
    }

    /** Stops without telling the listeners (finish and fix passes). */
    private void halt(Minecraft mc, String reason) {
        if (!running) return;
        running = false;
        paused = false;
        pausedForReconnect = false;
        noPlayerTicks = 0;
        lastStopReason = reason == null ? "" : reason;
        cancelNav();
        releaseInputs(mc);
        sneak.release(mc);
        if (timeline) dev.buildingmod.macro.playback.TimelineHooks.stop(mc);
        if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        LOG.info("Executor stopped: {}", lastStopReason);
    }

    private void finish(Minecraft mc) {
        BuildReport report = null;
        BuildChecker checker = V4Services.checker;
        if (buildRun != null && buildRun.isBuild() && Settings.checkBuildAtEnd && checker != null && !coopFollower()) {
            BuildChecker.Result r = null;
            try {
                r = checker.check(mc, buildRun);
            } catch (RuntimeException | LinkageError e) {
                LOG.warn("Build check failed", e);
            }
            if (r != null) {
                if (fixPass == 0) wrongAtFirstCheck = r.wrong();
                if (r.wrong() > 0 && r.fix() != null && Settings.autoFixBuild && fixPass < MAX_FIX_PASSES) {
                    fixPass++;
                    chat(mc, "§e[Macro] Build check: " + r.wrong() + " block" + (r.wrong() == 1 ? " is" : "s are")
                            + " wrong or missing. Fixing them now" + (fixPass > 1 ? " (try " + fixPass + ")" : "") + "...");
                    halt(mc, "");
                    begin(mc, r.fix(), RunListener.Start.FIX_PASS);
                    return;
                }
                report = new BuildReport(r.checked(), wrongAtFirstCheck, Math.max(0, wrongAtFirstCheck - r.wrong()),
                        r.wrong(), r.notLoaded(), r.firstWrong() == null ? "" : r.firstWrong());
                if (report.allGood()) {
                    chat(mc, "§a[Macro] ✔ Build check: all " + r.checked() + " blocks are right"
                            + (report.fixed() > 0 ? " (" + report.fixed() + " fixed)" : "") + "!"
                            + (r.notLoaded() > 0 ? " " + r.notLoaded() + " were too far away to check." : ""));
                } else {
                    chat(mc, "§c[Macro] ⚠ Build check: " + report.stillWrong() + " block" + (report.stillWrong() == 1 ? " is" : "s are")
                            + " still wrong" + (report.firstWrong().isEmpty() ? "" : ", for example at " + report.firstWrong())
                            + (Settings.autoFixBuild ? "." : ". Turn on \"Fix wrong blocks\" in settings to fix them."));
                }
            }
        }
        halt(mc, "");
        lastStopReason = "";
        BuildReport done = report;
        fire(l -> l.finished(mc, done));
        // Next task in the queue, if any.
        if (V3Services.queue == null) return;
        MacroProgram next;
        try {
            next = V3Services.queue.poll();
        } catch (RuntimeException e) {
            LOG.warn("Task queue failed", e);
            return;
        }
        if (next != null) {
            LOG.info("Executor: next queued task '{}'", next.name());
            start(mc, next);
        }
    }

    /** Dry run through the material planner: "Missing: 12 cobblestone, ..." or "". Never blocks the start. */
    private static String dryRun(Minecraft mc, MacroProgram program) {
        if (V3Services.materials == null || mc.player == null) return "";
        // Creative: every block comes from the creative inventory, nothing can be missing.
        if (dev.buildingmod.macro.inventory.CreativeSupply.active(mc)) return "";
        try {
            var missing = Plan.missing(V3Services.materials.required(mc, program), V3Services.materials.available(mc));
            return missing.isEmpty() ? "" : "Missing: " + Plan.describeMissing(missing, 4);
        } catch (RuntimeException e) {
            LOG.warn("Material dry run failed", e);
            return "";
        }
    }

    @Override public boolean isRunning() { return running; }
    @Override public boolean isPaused() { return running && paused; }
    @Override public String lastStopReason() { return lastStopReason; }

    @Override
    public double progress() {
        if (program == null || steps.isEmpty()) return 0;
        double inRep = Math.min(1.0, stepIndex / (double) steps.size());
        if (reps == Integer.MAX_VALUE) return inRep;
        return Math.min(1.0, (rep + inRep) / reps);
    }

    // ------------------------------------------------------------------ extra info for the HUD

    public long elapsedTicks() { return elapsedTicks; }
    /** Current repetition (1-based) and total (Integer.MAX_VALUE = until stopped). */
    public int repetition() { return rep + 1; }
    public int repetitions() { return reps; }
    /** Current segment (1-based) and total. */
    public int segment() { return steps.isEmpty() || stepIndex >= steps.size() ? 0 : steps.get(stepIndex).segment() + 1; }
    public int segments() { return program == null ? 0 : program.segments().size(); }
    /** What the executor is doing right now, e.g. "Placing minecraft:cobblestone". */
    public String activity() {
        if (!notice.isEmpty()) return notice;
        if (isClearStep()) return "Clearing the area (" + (clearEndsAt - stepIndex) + " left)";
        if (fixPass > 0 && running) {
            String d = steps.isEmpty() || stepIndex >= steps.size() ? "" : describe(steps.get(stepIndex).action());
            return "Fixing: " + d;
        }
        return steps.isEmpty() || stepIndex >= steps.size() ? "" : describe(steps.get(stepIndex).action());
    }
    public String programName() { return program == null ? "" : program.name(); }
    /** Dry-run warning of the current program ("" = fine). */
    public String startWarning() { return startWarning; }
    /** Increments on every start, including tasks taken from the queue. */
    public int programsStarted() { return programsStarted; }
    /** Loop mode: repeat until stopped (F8). Applies to the next start and to a running program. */
    public void setLoop(boolean loop) {
        this.loop = loop;
        if (running && program != null) reps = Plan.repetitions(program, Settings.repetitions, loop);
    }
    public boolean isLoop() { return loop; }
    /** v4: what the current run's original program wants where (null before the first start). */
    public BuildRun buildRun() { return buildRun; }
    /** v4: 0 = building, 1..2 = fixing wrong blocks after the end-of-build check. */
    public int fixPass() { return fixPass; }
    /** v4: busy clearing the build area. */
    public boolean isClearing() { return running && (clearPending || isClearStep()); }
    /** v4 resume: repetition (0-based) and the step running now: {rep, segment, index}. */
    public int[] position() {
        if (steps.isEmpty() || stepIndex >= steps.size()) return new int[]{rep, segments(), 0};
        Step s = steps.get(stepIndex);
        // Timeline steps are frame chunks: resume (semantic plan) at the first action of the chunk.
        if (timeline) return new int[]{rep, s.segment(), Timeline.semanticIndex(program, s)};
        return new int[]{rep, s.segment(), Math.max(0, s.index())};
    }

    // ------------------------------------------------------------------ steps

    /**
     * Semantic mode replaying a recording (moved, edited...): wait until the recorded moment of this
     * place/break/use, counted from the first one of the repetition. Not for schematics, clearing,
     * fix passes or co-op (their order is not the recording's).
     */
    private boolean clickTooEarly(Step step) {
        if (timeline || step.index() < 0 || !BlockClicks.timed(step.action()) || fixPass > 0 || isClearStep()) return false;
        if (program == null || program.raw() == null || program.raw().isEmpty() || coopActive()) return false;
        return clickClock.early(elapsedTicks, step.action().tick());
    }

    private void beginStep() {
        phase = 0;
        stepTicks = 0;
        attempts = 0;
        navStarted = false;
        walkBest = Double.MAX_VALUE;
        walkSinceBest = 0;
        rawIndex = 0;
        teleportFrom = null;
        returning = false;
        pathBack = false;
        pathBackFine = false;
        offPath.reset();
        walkFallback = false;
        resupplying = false;
        breakingId = "";
        notice = "";
    }

    private TaskStatus run(Minecraft mc, LocalPlayer player, Step step) {
        MacroAction a = step.action();
        Placement pl = step.placement();

        // Knocked off course: walk back to where we should be before doing anything else.
        // Checked once when the step begins; reaching a block later moves the player on purpose.
        boolean movesItself = a instanceof MacroAction.MoveTo || a instanceof MacroAction.Command;
        if (stepTicks == 0 && !movesItself && anchor != null && player.position().distanceTo(anchor) > OFF_COURSE) {
            returning = true;
        }
        if (returning) {
            notice = "Pushed off course, walking back";
            TaskStatus back = navigate(mc, player, BlockPos.containing(anchor), ARRIVE_RANGE);
            if (back.state() != TaskStatus.State.DONE) return back;
            notice = "";
            returning = false;
            navStarted = false;
        }

        if (step.synthetic() && stepTicks == 0 && a instanceof MacroAction.MoveTo m && spliceRoute(mc, player, step, pl.toWorld(m.rel()))) {
            return TaskStatus.RUNNING; // the route's first step runs next tick
        }

        return switch (a) {
            case MacroAction.MoveTo m -> moveTo(mc, player, pl.toWorld(m.rel()),
                    step.synthetic() && (fixPass > 0 || BuildChecker.isFixProgram(program)) ? FIX_START_RANGE : ARRIVE_RANGE);
            case MacroAction.PlaceBlock p -> place(mc, player, pl, p);
            case MacroAction.BreakBlock b -> breakBlock(mc, player, pl.toWorld(b.rel()));
            case MacroAction.UseOnBlock u -> useOn(mc, player, pl.toWorld(u.rel()), pl.rotation().rotate(u.face()), u.itemId());
            case MacroAction.UseItem u -> useItem(mc, player, u.itemId());
            case MacroAction.Command c -> command(player, c);
            case MacroAction.GuiClick g -> guiClick(mc, player, g);
            case MacroAction.RawInput r -> raw(mc, player, r, pl);
        };
    }

    /**
     * Far walk to a segment origin: ask the route planner (homes). If it uses a teleport, its actions
     * (ABSOLUTE positions, so an identity placement) replace this step. Returns true if spliced.
     */
    private boolean spliceRoute(Minecraft mc, LocalPlayer player, Step step, BlockPos target) {
        if (Services.routes == null || player.position().distanceTo(Vec3.atBottomCenterOf(target)) < ROUTE_MIN_DISTANCE) {
            return false;
        }
        List<MacroAction> route;
        try {
            route = Services.routes.plan(mc, target);
        } catch (RuntimeException e) {
            LOG.warn("Route planner failed; walking", e);
            return false;
        }
        if (route == null || route.size() <= 1) return false; // plain walk: nothing to gain
        List<Step> spliced = new java.util.ArrayList<>(steps.subList(0, stepIndex));
        for (MacroAction r : route) spliced.add(new Step(step.repetition(), step.segment(), -1, r, ABSOLUTE, false));
        spliced.addAll(steps.subList(stepIndex + 1, steps.size()));
        steps = spliced;
        beginStep();
        stepTicks = -1; // tick() adds 1, so the first route step starts at 0
        return true;
    }

    private TaskStatus moveTo(Minecraft mc, LocalPlayer player, BlockPos target, double range) {
        // Walked here sneaking (e.g. along an edge): sneak too when we steer ourselves. Baritone keeps its own footing.
        if (recordedSneak() && (Services.navigator == null || walkFallback)) sneak.want();
        TaskStatus s = navigate(mc, player, target, range);
        if (s.state() == TaskStatus.State.DONE) anchor = player.position();
        return s;
    }

    private TaskStatus place(Minecraft mc, LocalPlayer player, Placement pl, MacroAction.PlaceBlock p) {
        BlockPos target = pl.toWorld(p.rel());
        String base = BlockIds.baseId(p.blockId());
        Map<String, String> props = PlaceAim.rotate(BlockIds.props(p.blockId()), pl.rotation());
        BlockState here = mc.level.getBlockState(target);
        boolean recSneak = recordedSneak();
        if (blockId(here).equals(base)) {
            if (recSneak) sneak.want(); // keep sneaking into the next sneaking step (no gap at an edge)
            if (phase == 1 && !propsMatch(here, props)) {
                LOG.warn("Placed {} at {} but its state is {}, wanted {}", base, pos(target), here, props);
            }
            if (phase == 1) fire(l -> l.blockPlaced(mc, target, base));
            return TaskStatus.DONE;
        }

        // Something else is in the way: mine it first.
        if (!here.isAir() && !here.canBeReplaced()) {
            notice = "Clearing " + blockId(here) + " to place " + base;
            TaskStatus b = breakBlock(mc, player, target);
            if (b.state() != TaskStatus.State.DONE) return b;
            notice = "";
            phase = 0;
            attempts = 0;
            return TaskStatus.RUNNING;
        }

        // Pick the face to click: the one that gives the right axis/half, else the recorded one, else any.
        Direction recorded = p.face() == null ? null : pl.rotation().rotate(p.face());
        Direction face = null;
        BlockPos against = null;
        for (Direction d : PlaceAim.faceOrder(recorded, props)) {
            BlockPos n = target.relative(d.getOpposite());
            if (solid(mc, n)) {
                face = d;
                against = n;
                break;
            }
        }
        if (against == null) return TaskStatus.failed("Nothing to place " + base + " against at " + pos(target) + " (no block next to it)");
        Vec3 hit = Vec3.atCenterOf(against).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        if (face.getAxis().isHorizontal()) hit = hit.add(0, PlaceAim.sideHitYOffset(props), 0);

        // The player stands where the block goes (e.g. a schematic loaded at the feet): step aside first,
        // or the server refuses the placement and the step fails after a few tries.
        if (player.getBoundingBox().intersects(new AABB(target))) {
            BlockPos spot = standSpot(mc, player, target);
            if (spot == null) return TaskStatus.failed("You are standing where " + base + " goes at " + pos(target)
                    + " and there is no free spot next to it");
            notice = "Stepping out of the way";
            TaskStatus s = navigate(mc, player, spot, 0.45);
            if (s.state() == TaskStatus.State.DONE) {
                notice = "";
                anchor = player.position();
                navStarted = false;
                walkBest = Double.MAX_VALUE;
                walkSinceBest = 0;
                return TaskStatus.RUNNING;
            }
            return s;
        }

        TaskStatus reach = reach(mc, player, target, hit);
        if (reach.state() != TaskStatus.State.DONE) return reach;

        TaskStatus item = select(mc, player, itemFor(base));
        if (item.state() != TaskStatus.State.DONE) return item;

        // Against a chest, door, crafting table…: without shift the click opens/uses it instead of placing.
        // Also when the player was sneaking here while recording. Wait until the server knows we sneak.
        if (recSneak || dev.buildingmod.macro.sneak.SneakRules.reactsToUse(mc.level.getBlockState(against).getBlock().getClass())) {
            sneak.want();
            if (!sneak.ready(player)) {
                notice = "Sneaking to place";
                return TaskStatus.RUNNING;
            }
            notice = "";
        }

        if (phase == 1) { // placed last tick, but not there
            if (++attempts >= PLACE_ATTEMPTS) {
                return TaskStatus.failed("Could not place " + base + " at " + pos(target));
            }
            phase = 0;
        }
        if (phase == 0) {
            float yaw0 = player.getYRot(), pitch0 = player.getXRot();
            lookAt(player, hit);
            float[] aim = PlaceAim.aim(base, props);
            if (aim != null) {
                float y = player.getYRot(), x = player.getXRot();
                if (!Float.isNaN(aim[0])) {
                    y = aim[0];
                    x = Math.max(-40f, Math.min(40f, x));
                }
                if (!Float.isNaN(aim[1])) x = aim[1];
                CameraDriver.glideTo(player, y, x, AIM_GLIDE_TICKS);
                // The server reads the facing from the rotation it has: if the turn changes it, send the
                // turn first (this tick) and place next tick. Otherwise place now, like a quick player.
                if (!BlockClicks.sameFacing(yaw0, pitch0, y, x)) {
                    phase = 2;
                    return TaskStatus.RUNNING;
                }
            }
        }
        mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, against, false));
        phase = 1;
        // The client shows the placed block at once (prediction): done in this tick, no checking tick.
        BlockState after = mc.level.getBlockState(target);
        if (blockId(after).equals(base)) {
            if (!propsMatch(after, props)) {
                LOG.warn("Placed {} at {} but its state is {}, wanted {}", base, pos(target), after, props);
            }
            fire(l -> l.blockPlaced(mc, target, base));
            settleTicks = BlockClicks.SETTLE_TICKS;
            if (stepIndex < steps.size()) recent.add(new Recent(steps.get(stepIndex), target, base));
            return TaskStatus.DONE;
        }
        return TaskStatus.RUNNING;
    }

    /**
     * Between steps: a block placed a moment ago on the prediction is gone again (the server refused the
     * click). Put that step back in front so it is placed again now. Old entries are dropped.
     */
    private void redoRefusedPlacement(Minecraft mc) {
        if (mc.level == null) return;
        for (java.util.Iterator<Recent> it = recent.iterator(); it.hasNext(); ) {
            Recent r = it.next();
            if (!mc.level.isLoaded(r.target)) {
                it.remove();
                continue;
            }
            BlockState now = mc.level.getBlockState(r.target);
            if (!blockId(now).equals(r.base) && (now.isAir() || now.canBeReplaced())) {
                it.remove();
                LOG.info("Executor: the server took back {} at {}; placing it again", r.base, pos(r.target));
                if (!(steps instanceof ArrayList)) steps = new ArrayList<>(steps);
                steps.add(Math.min(stepIndex, steps.size()), r.step);
                settleTicks = BlockClicks.SETTLE_TICKS;
                return; // one per tick: the step runs now
            }
            if (--r.left <= 0) it.remove();
        }
    }

    /** The player held shift at the recording tick of the current step (false for schematics and hand-made steps). */
    private boolean recordedSneak() {
        if (program == null || stepIndex >= steps.size()) return false;
        Step st = steps.get(stepIndex);
        if (st.index() < 0 || st.synthetic()) return false; // clear, route and walk-to-start steps have no recorded tick
        return dev.buildingmod.macro.sneak.SneakRules.sneakingAt(program.raw(), st.action().tick());
    }

    /** facing/axis/half/type of the placed state equal what was asked (other props are free). */
    private static boolean propsMatch(BlockState state, Map<String, String> wanted) {
        String s = state.toString();
        int i = s.indexOf('[');
        Map<String, String> have = i < 0 ? Map.of() : BlockIds.props("x" + s.substring(i));
        for (String k : List.of("facing", "axis", "half", "type")) {
            if (wanted.containsKey(k) && have.containsKey(k) && !wanted.get(k).equals(have.get(k))) return false;
        }
        return true;
    }

    /** Item that places a block (wall_torch -> torch, redstone_wire -> redstone); the id itself if unknown. */
    private static String itemFor(String baseBlockId) {
        try {
            Item item = BuiltInRegistries.BLOCK.getValue(Identifier.parse(baseBlockId)).asItem();
            if (item != Items.AIR) return BuiltInRegistries.ITEM.getKey(item).toString();
        } catch (RuntimeException e) {
            LOG.debug("No item for {}", baseBlockId, e);
        }
        return baseBlockId;
    }

    private TaskStatus breakBlock(Minecraft mc, LocalPlayer player, BlockPos target) {
        BlockState state = mc.level.getBlockState(target);
        if (state.isAir() || !state.getFluidState().isEmpty() && state.canBeReplaced()) {
            if (phase >= 10) {
                mc.gameMode.stopDestroyBlock();
                String broke = breakingId;
                fire(l -> l.blockBroken(mc, target, broke));
            }
            areaWait.done(target);
            return TaskStatus.DONE;
        }
        // A drill just took this block out on the server; the client hears it in a tick or two.
        if (phase < 10 && areaWait.waiting(target, elapsedTicks)) {
            notice = "Waiting for the drill's blocks to fall";
            return TaskStatus.RUNNING;
        }
        Vec3 center = Vec3.atCenterOf(target);
        TaskStatus reach = reach(mc, player, target, center);
        if (reach.state() != TaskStatus.State.DONE) return reach;
        if (recordedSneak()) sneak.want();

        Direction face = faceToward(target, player.getEyePosition());
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        lookAt(player, hit);
        if (phase < 10) {
            if (!holdSpecialTool(mc, target)) {
                if (V3Services.tools != null) {
                    TaskStatus tool = away(player, V3Services.tools.ensureTool(mc, blockId(state)), "Getting a tool");
                    if (tool.state() != TaskStatus.State.DONE) return tool;
                    lookAt(player, hit); // the tool keeper may have turned the camera
                } else if (Services.inventory != null) {
                    Services.inventory.selectToolFor(mc, blockId(state));
                }
                // A drill breaks a whole cube: never mine with one unless the picker said it is safe.
                if (V4Services.breakTools != null) {
                    try {
                        V4Services.breakTools.putAwayAreaTool(mc);
                    } catch (RuntimeException | LinkageError e) {
                        LOG.warn("putAwayAreaTool failed", e);
                    }
                }
            }
            notice = "";
            breakingId = blockId(state);
            mc.gameMode.startDestroyBlock(target, face);
            phase = 10;
            attempts = stepTicks;
        } else {
            mc.gameMode.continueDestroyBlock(target, face);
        }
        // Instamine, creative, a drill or the last hit of a dig: the block is gone on the client now.
        // Done in this same tick, so the next block starts on the next tick like a held mouse button.
        if (mc.level.getBlockState(target).isAir()) {
            int area = BlockClicks.heldAreaSize(mc);
            if (area > 1) areaWait.broke(target, area, elapsedTicks);
            String broke = breakingId;
            fire(l -> l.blockBroken(mc, target, broke));
            settleTicks = BlockClicks.SETTLE_TICKS;
            return TaskStatus.DONE;
        }
        if (stepTicks - attempts > BREAK_TIMEOUT) {
            mc.gameMode.stopDestroyBlock();
            return TaskStatus.failed("Could not break " + blockId(state) + " at " + pos(target));
        }
        return TaskStatus.RUNNING;
    }

    /** v4: a special tool (drill / instamine) for this break, if the picker finds a safe one. */
    private boolean holdSpecialTool(Minecraft mc, BlockPos target) {
        if (V4Services.breakTools == null || !Settings.useSpecialTools) return false;
        try {
            return V4Services.breakTools.holdFor(mc, buildRun, target, isClearStep());
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("Special tool picker failed", e);
            return false;
        }
    }

    private TaskStatus useOn(Minecraft mc, LocalPlayer player, BlockPos target, Direction face, String itemId) {
        boolean recSneak = recordedSneak();
        if (phase >= 1) {
            if (recSneak) sneak.want();
            return ++phase > 5 ? TaskStatus.DONE : TaskStatus.RUNNING; // let the click land
        }
        Vec3 hit = Vec3.atCenterOf(target).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        TaskStatus reach = reach(mc, player, target, hit);
        if (reach.state() != TaskStatus.State.DONE) return reach;
        if (itemId != null && !itemId.isEmpty()) {
            TaskStatus item = select(mc, player, itemId);
            if (item.state() != TaskStatus.State.DONE) return item;
        }
        if (recSneak) { // sneak-right-click as recorded (e.g. use an item on a chest instead of opening it)
            sneak.want();
            if (!sneak.ready(player)) return TaskStatus.RUNNING;
        }
        lookAt(player, hit);
        mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, target, false));
        phase = 1;
        return TaskStatus.RUNNING;
    }

    private TaskStatus useItem(Minecraft mc, LocalPlayer player, String itemId) {
        if (recordedSneak()) sneak.want();
        if (phase == 0) {
            TaskStatus item = select(mc, player, itemId);
            if (item.state() != TaskStatus.State.DONE) return item;
            ItemStack stack = player.getMainHandItem();
            int hold = stack.getUseDuration(player);
            if (hold > 0) {
                // Eating/drinking/bow: hold use like the player did.
                mc.options.keyUse.setDown(true);
                attempts = Math.min(hold, 100) + 5;
            } else {
                mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                attempts = 4;
            }
            phase = 1;
            return TaskStatus.RUNNING;
        }
        if (--attempts > 0) return TaskStatus.RUNNING;
        mc.options.keyUse.setDown(false);
        return TaskStatus.DONE;
    }

    private TaskStatus command(LocalPlayer player, MacroAction.Command c) {
        if (phase == 0) {
            String cmd = c.command().startsWith("/") ? c.command().substring(1) : c.command();
            teleportFrom = player.position();
            player.connection.sendCommand(cmd);
            phase = 1;
            return TaskStatus.RUNNING;
        }
        if (!c.teleports()) {
            if (stepTicks < 10) return TaskStatus.RUNNING; // give the server a moment (GUI may open)
            return TaskStatus.DONE;
        }
        if (phase == 1) {
            if (player.position().distanceTo(teleportFrom) > 8) {
                phase = 2;
                attempts = stepTicks;
            } else if (stepTicks > TELEPORT_TIMEOUT) {
                return TaskStatus.failed("/" + c.command() + " did not teleport within 10 s");
            }
            return TaskStatus.RUNNING;
        }
        // Teleported: wait a second for chunks, then this is the new anchor.
        if (stepTicks - attempts < 20) return TaskStatus.RUNNING;
        anchor = player.position();
        return TaskStatus.DONE;
    }

    private TaskStatus guiClick(Minecraft mc, LocalPlayer player, MacroAction.GuiClick g) {
        var menu = player.containerMenu;
        boolean wantsContainer = g.title() != null && !g.title().isBlank() && !g.title().equalsIgnoreCase("inventory")
                && !g.title().equalsIgnoreCase("crafting");
        if (phase == 0) {
            if (wantsContainer && menu == player.inventoryMenu) {
                if (stepTicks > GUI_TIMEOUT) return TaskStatus.failed("The menu \"" + g.title() + "\" did not open");
                return TaskStatus.RUNNING;
            }
            if (g.slot() >= 0 && g.slot() < menu.slots.size() && g.expectedItemId() != null && !g.expectedItemId().isEmpty()) {
                ItemStack inSlot = menu.slots.get(g.slot()).getItem();
                if (!itemId(inSlot).equals(g.expectedItemId())) {
                    if (stepTicks > 40) {
                        return TaskStatus.failed("Slot " + g.slot() + " in \"" + g.title() + "\" holds " + itemId(inSlot)
                                + ", expected " + g.expectedItemId());
                    }
                    return TaskStatus.RUNNING; // contents may still be arriving
                }
            }
            if (!click(mc, player, menu.containerId, g.slot(), g.button(), g.clickType())) {
                return TaskStatus.failed("Could not click slot " + g.slot() + " in \"" + g.title() + "\"");
            }
            phase = 1;
            attempts = stepTicks;
            return TaskStatus.RUNNING;
        }
        if (stepTicks - attempts < 3) return TaskStatus.RUNNING;
        // Last click of a GUI sequence: close the container like the player would.
        // Timeline mode: menu-open ticks between clicks are idle frame chunks; look past them.
        boolean nextIsGui = false;
        for (int k = stepIndex + 1; k < steps.size(); k++) {
            MacroAction na = steps.get(k).action();
            if (na instanceof MacroAction.GuiClick) {
                nextIsGui = true;
                break;
            }
            if (!(timeline && na instanceof MacroAction.RawInput r && Timeline.idle(r))) break;
        }
        if (!nextIsGui && player.containerMenu != player.inventoryMenu) player.closeContainer();
        return TaskStatus.DONE;
    }

    private TaskStatus raw(Minecraft mc, LocalPlayer player, MacroAction.RawInput r, Placement pl) {
        sneak.yieldToFrames(); // the recorded frames hold or release shift themselves
        List<Frame> frames = r.frames();
        if (frames == null || rawIndex >= frames.size()) {
            releaseInputs(mc);
            anchor = player.position();
            return TaskStatus.DONE;
        }
        Frame f = frames.get(rawIndex);
        if (timeline && !Plan.isWait(f)) {
            TaskStatus off = keepOnPath(mc, player, f, rawIndex > 0 ? frames.get(rawIndex - 1) : null);
            if (off != null) return off;
        }
        int i0 = rawIndex++;
        if (Plan.isWait(f)) {
            releaseInputs(mc); // wait tick: no keys, camera and hotbar untouched
            return TaskStatus.RUNNING;
        }
        List<String> ids = program.raw() == null ? List.of() : program.raw().keyIds();
        KeyMapping[] keys = new KeyMapping[ids.size()];
        for (int i = 0; i < keys.length; i++) keys[i] = TrackedKeys.byId(mc.options, ids.get(i));
        Frame next = i0 + 1 < frames.size() ? frames.get(i0 + 1) : null;
        if (next != null && Plan.isWait(next)) next = null;
        // Recording tick of this frame: RawInput.tick() is where the run starts in program.raw().
        int tick = r.tick() >= 0 ? r.tick() + i0 : -1;
        dev.buildingmod.macro.playback.FrameDriver.apply(mc, player, program.raw(), tick, keys, f, next,
                Plan.yawOffset(pl.rotation()));
        return TaskStatus.RUNNING;
    }

    /**
     * Timeline mode, before frame f: if something pushed the player too far from where the recording
     * was at this tick, walk back there first (the frames wait, so no block is placed or broken from
     * the wrong spot), or stop and say why when pushed far away. null = on the path, replay the frame.
     */
    private TaskStatus keepOnPath(Minecraft mc, LocalPlayer player, Frame f, Frame prev) {
        // The recording itself jumps here (teleport, pearl, portal): the movement module starts a new
        // anchor with this frame, so there is nothing to compare yet.
        boolean recJump = prev != null && prev.hasPos() && f.hasPos()
                && Math.hypot(f.pos()[0] - prev.pos()[0], f.pos()[2] - prev.pos()[2]) > OffPath.TOO_FAR;
        double[] t = player.isPassenger() || recJump ? null : dev.buildingmod.macro.movement.MovementReplay.INSTANCE.targetFor(f);
        if (t == null) {
            if (pathBack) endPathBack();
            offPath.reset();
            return null;
        }
        double err = Math.hypot(t[0] - player.getX(), t[2] - player.getZ());
        OffPath.Verdict v = offPath.update(err);
        if (v == OffPath.Verdict.TOO_FAR) {
            if (navStarted) cancelNav();
            stopWalking(mc);
            releaseInputs(mc);
            boolean falling = !mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class,
                    player.getBoundingBox().inflate(2.0)).isEmpty();
            return TaskStatus.failed(dev.buildingmod.macro.safety.SafetyRules.pushReason(player.isInLava(), player.isInWater(),
                    falling, player.hurtTime > 0, player.onGround(), err));
        }
        if (v == OffPath.Verdict.ON_PATH && !pathBack) return null;
        if (!pathBack) {
            LOG.info("Timeline: {} blocks off the recording, walking back before the next frame",
                    String.format(java.util.Locale.ROOT, "%.1f", err));
            pathBack = true;
            releaseInputs(mc); // the replayed keys must not keep walking the wrong way
            navStarted = false;
            walkBest = Double.MAX_VALUE;
            walkSinceBest = 0;
        }
        notice = "Pushed off course, walking back";
        // Flying: stay at this height (no path through the air); on foot: the recorded spot.
        double y = player.getAbilities().flying ? player.getY() : t[1];
        if (!pathBackFine) {
            TaskStatus back = navigate(mc, player, BlockPos.containing(t[0], y, t[2]), ARRIVE_RANGE);
            if (back.state() != TaskStatus.State.DONE) return back;
            pathBackFine = true;
            walkBest = Double.MAX_VALUE;
            walkSinceBest = 0;
        }
        // The navigator stops anywhere within ARRIVE_RANGE of the block; clicks need the exact spot
        // (the drift correction then removes what is left once the frames go on).
        if (err > PATH_BACK_EXACT) return walk(mc, player, new Vec3(t[0], player.getY(), t[2]), err);
        stopWalking(mc);
        endPathBack();
        return null;
    }

    /** Walking back ends this close (blocks, horizontal) to where the recording was. */
    private static final double PATH_BACK_EXACT = 0.3;

    private void endPathBack() {
        pathBack = false;
        pathBackFine = false;
        navStarted = false;
        notice = "";
        offPath.reset();
    }

    // ------------------------------------------------------------------ movement

    /** Navigator if present, else a straight-line walk. DONE once within range (feet to block bottom centre). */
    private TaskStatus navigate(Minecraft mc, LocalPlayer player, BlockPos target, double range) {
        Vec3 goal = Vec3.atBottomCenterOf(target);
        double dist = player.position().distanceTo(goal);
        if (dist <= range) {
            if (navStarted) cancelNav();
            stopWalking(mc);
            return TaskStatus.DONE;
        }
        Navigator nav = Services.navigator;
        if (nav != null && !walkFallback) {
            if (!navStarted) {
                nav.goTo(target, range);
                navStarted = true;
            }
            TaskStatus s = nav.tick(mc);
            if (s.state() == TaskStatus.State.DONE) {
                navStarted = false;
                // Navigator thinks it's there; accept if close enough, else try again.
                return player.position().distanceTo(goal) <= range + 1.0 ? TaskStatus.DONE : TaskStatus.RUNNING;
            }
            if (s.state() == TaskStatus.State.FAILED) {
                // No Baritone, or no path found: try a straight walk (it stops itself when stuck).
                LOG.info("Navigator failed ({}); walking in a straight line", s.reason());
                navStarted = false;
                walkFallback = true;
                return TaskStatus.RUNNING;
            }
            return s;
        }
        return walk(mc, player, goal, dist);
    }

    private TaskStatus walk(Minecraft mc, LocalPlayer player, Vec3 goal, double dist) {
        navStarted = true;
        Vec3 d = goal.subtract(player.position());
        CameraDriver.glideTo(player, Geometry.yawTo(d.x, d.z), player.getXRot(), AIM_GLIDE_TICKS);
        mc.options.keyUp.setDown(true);
        mc.options.keyJump.setDown(player.horizontalCollision || (d.y > 0.5 && player.onGround()));
        if (dist < walkBest - 0.05) {
            walkBest = dist;
            walkSinceBest = 0;
        } else if (++walkSinceBest > Math.max(5, Settings.stuckTimeoutSeconds) * 20) {
            stopWalking(mc);
            return TaskStatus.failed("Stuck walking to " + pos(BlockPos.containing(goal)));
        }
        return TaskStatus.RUNNING;
    }

    /** Gets within interaction range of `hit`; walks next to the target block when too far. */
    private TaskStatus reach(Minecraft mc, LocalPlayer player, BlockPos target, Vec3 hit) {
        double range = player.blockInteractionRange() - 0.5;
        if (player.getEyePosition().distanceTo(hit) <= range) {
            if (navStarted) {
                cancelNav();
                stopWalking(mc);
                anchor = player.position();
            }
            return TaskStatus.DONE;
        }
        notice = "Walking to " + pos(target);
        TaskStatus s = navigate(mc, player, target, Math.max(1.5, range - 1.0));
        if (s.state() == TaskStatus.State.DONE) {
            notice = "";
            anchor = player.position();
            return player.getEyePosition().distanceTo(hit) <= range + 0.5 ? TaskStatus.DONE : TaskStatus.RUNNING;
        }
        return s;
    }

    private void cancelNav() {
        if (Services.navigator != null && Services.navigator.isActive()) Services.navigator.cancel();
        navStarted = false;
    }

    private static void stopWalking(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    /** null while resupplying: safety then skips its push and stuck checks (the trip is intended). */
    private SafetyMonitor.ExpectedState expected(LocalPlayer player) {
        if (resupplying) return null;
        boolean moving = navStarted || (stepIndex < steps.size() && (steps.get(stepIndex).action() instanceof MacroAction.MoveTo
                || steps.get(stepIndex).action() instanceof MacroAction.RawInput
                || steps.get(stepIndex).action() instanceof MacroAction.Command));
        Vec3 at = anchor != null ? anchor : player.position();
        return new SafetyMonitor.ExpectedState(at.x, at.y, at.z, moving ? Double.MAX_VALUE : SAFETY_TOLERANCE);
    }

    // ------------------------------------------------------------------ items

    /** Selects itemId in the hotbar: the inventory module resupplies; without it, only the hotbar is searched. */
    private TaskStatus select(Minecraft mc, LocalPlayer player, String itemId) {
        InventoryManager inv = Services.inventory;
        if (inv != null) {
            TaskStatus s = away(player, inv.ensureSelected(mc, itemId, 1), "Getting " + itemId);
            if (s.state() == TaskStatus.State.FAILED && s.reason().isEmpty()) return TaskStatus.failed("Out of " + itemId);
            return s;
        }
        if (itemId(player.getMainHandItem()).equals(itemId)) return TaskStatus.DONE;
        for (int i = 0; i < 9; i++) {
            if (itemId(player.getInventory().getItem(i)).equals(itemId)) {
                player.getInventory().setSelectedSlot(i);
                return TaskStatus.DONE;
            }
        }
        return TaskStatus.failed("Out of " + itemId + " (none left in your inventory)");
    }

    /**
     * Wraps a module call that may take the player away (chest, shop, crafting table, /home).
     * RUNNING: no push/stuck checks meanwhile. When it ends after being away: walk back to the work
     * spot (anchor) if needed and redo the current step from the top. FAILED passes through.
     */
    private TaskStatus away(LocalPlayer player, TaskStatus s, String what) {
        if (s.state() == TaskStatus.State.RUNNING) {
            resupplying = true;
            notice = what;
            return s;
        }
        boolean wasAway = resupplying;
        resupplying = false;
        if (s.state() == TaskStatus.State.FAILED) return s;
        notice = "";
        if (wasAway) {
            phase = 0;
            attempts = 0;
            navStarted = false;
            returning = anchor != null && player.position().distanceTo(anchor) > OFF_COURSE;
            return TaskStatus.RUNNING;
        }
        return TaskStatus.DONE;
    }

    // ------------------------------------------------------------------ helpers

    /** A container click (26.3: handleContainerInput with ContainerInput, formerly ClickType). Unknown types = PICKUP. */
    private static boolean click(Minecraft mc, LocalPlayer player, int containerId, int slot, int button, String clickType) {
        ContainerInput input;
        try {
            input = ContainerInput.valueOf(clickType);
        } catch (IllegalArgumentException | NullPointerException e) {
            input = ContainerInput.PICKUP;
        }
        mc.gameMode.handleContainerInput(containerId, slot, button, input, player);
        return true;
    }

    private void releaseInputs(Minecraft mc) {
        if (mc.options == null) return;
        dev.buildingmod.macro.playback.FrameDriver.release(TrackedKeys.all(mc.options).toArray(new KeyMapping[0]));
    }

    private static void lookAt(LocalPlayer player, Vec3 target) {
        Vec3 d = target.subtract(player.getEyePosition());
        // Aim is exact at once (raycasts, placing); the view turns there smoothly.
        CameraDriver.glideTo(player, Geometry.yawTo(d.x, d.z), Geometry.pitchTo(d.x, d.y, d.z), AIM_GLIDE_TICKS);
    }

    /** How long the view takes to turn to a new aim (the aim itself is exact at once). */
    private static final float AIM_GLIDE_TICKS = 3f;

    private static Direction faceToward(BlockPos block, Vec3 eye) {
        Vec3 d = eye.subtract(Vec3.atCenterOf(block));
        double ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
        if (ay >= ax && ay >= az) return d.y > 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return d.x > 0 ? Direction.EAST : Direction.WEST;
        return d.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** Nearest spot 2-3 blocks from target where the player can stand (air at feet and head, solid floor). */
    private static BlockPos standSpot(Minecraft mc, LocalPlayer player, BlockPos target) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dy = 0; dy >= -1; dy--) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    int ring = Math.max(Math.abs(dx), Math.abs(dz));
                    if (ring < 2) continue;
                    BlockPos feet = target.offset(dx, dy, dz);
                    if (!free(mc, feet) || !free(mc, feet.above()) || !solid(mc, feet.below())) continue;
                    double d = player.position().distanceToSqr(Vec3.atBottomCenterOf(feet)) + Math.abs(dy) * 4;
                    if (d < bestD) {
                        bestD = d;
                        best = feet;
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean free(Minecraft mc, BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        return s.getCollisionShape(mc.level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    private static boolean solid(Minecraft mc, BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        return !s.isAir() && !s.canBeReplaced();
    }

    static String blockId(BlockState s) {
        return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    static String itemId(ItemStack s) {
        return s.isEmpty() ? "minecraft:air" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    private static String pos(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    static String describe(MacroAction a) {
        return switch (a) {
            case MacroAction.MoveTo m -> "Walking";
            case MacroAction.PlaceBlock p -> "Placing " + shortId(BlockIds.baseId(p.blockId()));
            case MacroAction.BreakBlock b -> "Breaking " + shortId(b.blockId());
            case MacroAction.UseOnBlock u -> "Using block";
            case MacroAction.UseItem u -> "Using " + shortId(u.itemId());
            case MacroAction.Command c -> "/" + c.command();
            case MacroAction.GuiClick g -> "Clicking in " + g.title();
            case MacroAction.RawInput r -> "Replaying input";
        };
    }

    private static String shortId(String id) {
        return id != null && id.startsWith("minecraft:") ? id.substring(10) : String.valueOf(id);
    }

    /** Sends a chat line to the player (used for stop reasons so they stay readable). */
    static void chat(Minecraft mc, String text) {
        if (mc.player != null) {
            dev.buildingmod.macro.ui.Notice.remember(text);
            mc.player.sendSystemMessage(Component.literal(text));
        }
    }
}
