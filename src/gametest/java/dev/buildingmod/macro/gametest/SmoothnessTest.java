package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.gametest.SmoothSampler.Mode;
import dev.buildingmod.macro.gametest.SmoothSampler.Render;
import dev.buildingmod.macro.gametest.SmoothSampler.Tick;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Smoothness regression tests (HANDOFF T9): record a real session with real key presses and real
 * mouse movement, replay it, and compare what the game did tick by tick and frame by frame
 * (ground truth from {@link SmoothSampler}, not from the mod's own files).
 *
 * Ids are SM… (S1–S8 belong to the sneak tests).
 * <ul>
 *   <li>S1 sneak: held shift (normal and "Sneak: Toggle") stays held for every replayed tick.</li>
 *   <li>S2 walk: P+S on a fresh recording uses timeline mode; replayed position within 0.1 block,
 *       camera, sneak, sprint and hotbar slot equal on every tick; no stalls.</li>
 *   <li>S3 camera: during replay the view moves on every render frame between two ticks (no 20 Hz steps).</li>
 *   <li>S4 creative: a build with an empty inventory completes without fetching from chests.</li>
 *   <li>S5 hotbar: a slot swap and the click that uses it happen in the same tick, like recorded.</li>
 * </ul>
 *
 * A check whose fix is not merged yet is not in {@link #ENFORCED}: its failure shows as PENDING in the
 * report and does not fail the build. When a fix lands, add its ids to ENFORCED; from then on any
 * failure of those checks fails the CI job (this test throws at the end).
 */
@SuppressWarnings("UnstableApiUsage")
public class SmoothnessTest implements FabricClientGameTest {
    /** Checks that must pass (CI goes red otherwise). */
    static final Set<String> ENFORCED = Set.of(
            // passing on the lead branch since sneak, movement and timeline mode merged (CI 2026-12-14 17:42)
            "SM1a", "SM1b", "SM2a", "SM2b", "SM2c", "SM2d", "SM2e", "SM2f", "SM2g",
            // camera between ticks: 0 of 312 in-between frames stepped since the camera fix (CI 2026-12-14 18:00)
            "SM3",
            // creative without chests and same-tick hotbar swap: passing since the slotUsed fix (CI 2026-12-14 18:10)
            "SM4", "SM5a", "SM5b");

    /** Which fix each check waits for (shown in the report while it is PENDING). */
    static final Map<String, String> WAITING_FOR = Map.ofEntries(
            Map.entry("SM1a", "sneak/shift thread (KeyDriver)"),
            Map.entry("SM1b", "sneak/shift thread (KeyDriver, Sneak: Toggle)"),
            Map.entry("SM2a", "lead: timeline mode for F7 on a recording"),
            Map.entry("SM2b", "timeline mode + movement-input thread (drift correction)"),
            Map.entry("SM2c", "timeline mode (camera tick-exact)"),
            Map.entry("SM2d", "timeline mode + sneak/shift thread"),
            Map.entry("SM2e", "timeline mode + movement-input thread"),
            Map.entry("SM2f", "timeline mode + hotbar thread"),
            Map.entry("SM2g", "timeline mode + sneak/sprint thread"),
            Map.entry("SM3", "per-frame camera thread (CameraDriver.onFrame hook)"),
            Map.entry("SM4", "creative item sourcing thread"),
            Map.entry("SM5a", "hotbar/inventory thread"),
            Map.entry("SM5b", "hotbar/inventory thread + place/break timing thread"));

    static final int Y = TestWorld.Y;
    /** Tolerances. */
    static final double MAX_POS_ERROR = 0.1;
    static final float MAX_ANGLE_ERROR = 0.5f;

    private ClientGameTestContext c;

    @Override
    public void runTest(ClientGameTestContext context) {
        c = context;
        TestWorld.c = context;
        try (TestSingleplayerContext sp = context.worldBuilder().create()) {
            TestWorld.server = sp.getServer();
            context.waitTicks(20);
            Kit.closeScreen(context); // welcome screen on a first join
            sp.getConnection().waitForChunksRender();
            setUp();
            run("SM1", this::sneak);
            run("SM2", this::walk);
            run("SM4/SM5", this::build);
            c.runOnClient(mc -> SmoothSampler.disarm());
        }
        Checks.write();
        List<String> bad = new ArrayList<>();
        for (String id : ENFORCED) if (Checks.failed(id)) bad.add(id);
        if (!bad.isEmpty()) {
            throw new AssertionError("Playback smoothness checks failed: " + bad + " (see test-report.md)");
        }
    }

    private void run(String part, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            Checks.LOG.error("smoothness {} stopped early", part, t);
            Checks.check(part, "smoothness part " + part + " finished", () -> {
                throw new AssertionError("stopped early: " + t);
            });
            Kit.closeScreen(c);
            stopAll();
        }
    }

    /** Soft or enforced check, depending on {@link #ENFORCED}. */
    private static void check(String id, String what, Checks.Body body) {
        if (ENFORCED.contains(id)) Checks.check(id, what, body);
        else Checks.checkPending(id, what, WAITING_FOR.getOrDefault(id, "its fix"), body);
    }

    // ---- setup -----------------------------------------------------------------------------------

    private void setUp() {
        Kit.cmd(TestWorld.server, "gamerule doMobSpawning false");
        Kit.cmd(TestWorld.server, "gamerule doDaylightCycle false");
        Kit.cmd(TestWorld.server, "time set day");
        Kit.cmd(TestWorld.server, "difficulty peaceful");
        TestWorld.clearArea();
        c.runOnClient(mc -> {
            mc.options.renderDistance().set(2); // more render frames per tick on CI's software GL
            mc.options.toggleCrouch().set(false);
            mc.options.toggleSprint().set(false);
            MacroServices.playback.setLoop(false);
            if (Services.executor instanceof ActionExecutor ae) ae.setLoop(false);
        });
        survival();
        home(0f, 20f);
    }

    private void survival() {
        Kit.cmd(TestWorld.server, "gamemode survival @a");
        Kit.cmd(TestWorld.server, "effect clear @a");
        c.waitTicks(2);
    }

    /** Stand still at 0.5 Y 0.5 with the given camera; waits until the player has settled. */
    private void home(float yaw, float pitch) {
        Kit.cmd(TestWorld.server, "tp @a 0.5 " + Y + " 0.5 " + yaw + " " + pitch);
        c.waitTicks(10);
        c.getInput().lookAt(yaw, pitch);
        c.waitTicks(2);
    }

    private void stopAll() {
        c.runOnClient(mc -> {
            if (MacroServices.capture.isRecording()) MacroServices.capture.cancel();
            if (MacroServices.playback.isPlaying()) MacroServices.playback.stop(mc);
            if (Services.executor != null && Services.executor.isRunning()) Services.executor.stop(mc, "test");
        });
        releaseAll();
    }

    private void releaseAll() {
        for (Function<Options, KeyMapping> k : List.<Function<Options, KeyMapping>>of(o -> o.keyUp, o -> o.keyLeft,
                o -> o.keyShift, o -> o.keyJump, o -> o.keySprint)) {
            c.getInput().releaseKey(k);
        }
        c.runOnClient(mc -> {
            mc.options.toggleCrouch().set(false);
            mc.options.keyShift.setDown(false);
            mc.options.toggleSprint().set(false);
            mc.options.keySprint.setDown(false);
        });
        c.waitTicks(2);
    }

    // ---- S1: sneak -------------------------------------------------------------------------------

    private void sneak() {
        sneakCase("SM1a", "held shift replays as held shift (Sneak: Hold)", false);
        sneakCase("SM1b", "held shift replays as held shift with Sneak: Toggle on", true);
    }

    private void sneakCase(String id, String what, boolean toggle) {
        home(0f, 20f);
        c.runOnClient(mc -> mc.options.toggleCrouch().set(toggle));
        c.waitTicks(2);
        c.runOnClient(mc -> SmoothSampler.arm(Mode.RECORD, null));
        Kit.combo(c, InputConstants.KEY_R);
        boolean recording = c.computeOnClient(mc -> MacroServices.capture.isRecording());
        c.waitTicks(5);
        if (toggle) {
            c.getInput().pressKey(o -> o.keyShift); // toggles sneak on
            c.waitTicks(40);
            c.getInput().pressKey(o -> o.keyShift); // and off again
        } else {
            c.getInput().holdKey(o -> o.keyShift);
            c.waitTicks(40);
            c.getInput().releaseKey(o -> o.keyShift);
        }
        c.waitTicks(10);
        Kit.combo(c, InputConstants.KEY_R);
        List<Tick> rec = recorded(c.computeOnClient(mc -> SmoothSampler.ticks()));
        Recording r = c.computeOnClient(mc -> {
            try {
                return MacroServices.store.loadLatest().orElse(null);
            } catch (IOException e) {
                return null;
            }
        });
        releaseAll();
        c.runOnClient(mc -> mc.options.toggleCrouch().set(toggle));

        // Replay with the raw engine: it uses the same FrameDriver/KeyDriver as timeline mode.
        home(0f, 20f);
        c.runOnClient(mc -> {
            mc.mouseHandler.grabMouse();
            SmoothSampler.arm(Mode.PLAY, null);
            if (r != null) MacroServices.playback.start(mc, r, false);
        });
        boolean[] pausedSeen = {false};
        int limit = (r == null ? 0 : r.ticks()) + 60;
        for (int i = 0; i < limit && c.computeOnClient(mc -> MacroServices.playback.isPlaying()); i++) {
            if (c.computeOnClient(mc -> MacroServices.playback instanceof dev.buildingmod.macro.playback.PlaybackEngine pe && pe.isPaused())) {
                pausedSeen[0] = true;
            }
            c.waitTick();
        }
        List<Tick> play = active(c.computeOnClient(mc -> SmoothSampler.ticks()));
        stopAll();

        check(id, what, () -> {
            Checks.expect(recording, "P+R did not start recording");
            Checks.expect(r != null, "no recording saved");
            int recShift = count(rec, Tick::shift);
            Checks.expect(recShift >= 35, "the recording itself only sneaked " + recShift + " ticks of 40 (test input problem)");
            Checks.expect(!play.isEmpty(), "nothing replayed" + (pausedSeen[0] ? " (playback paused: mouse not grabbed)" : ""));
            int best = Integer.MAX_VALUE, bestLag = 0;
            for (int lag = 0; lag <= 2; lag++) {
                int m = mismatches(rec, play, lag, Tick::shift);
                if (m < best) {
                    best = m;
                    bestLag = lag;
                }
            }
            int playShift = count(play, Tick::shift);
            Checks.expect(best == 0, "sneak differs on " + best + " ticks (recorded " + recShift + " sneaking ticks in "
                    + runs(rec, Tick::shift) + " run(s), replay " + playShift + " in " + runs(play, Tick::shift)
                    + " run(s), lag " + bestLag + "): rec " + pattern(rec, Tick::shift) + " / play " + pattern(play, Tick::shift)
                    + (pausedSeen[0] ? " (playback was paused: mouse not grabbed)" : ""));
        });
    }

    // ---- S2 + S3: walking with camera, sneak, sprint, jump, hotbar ---------------------------------

    private static final int WALK_TICKS = 200;

    private void walk() {
        home(0f, 20f);
        float degPerPixel = calibrateMouse();
        home(0f, 20f);
        c.runOnClient(mc -> SmoothSampler.arm(Mode.RECORD, null));
        Kit.combo(c, InputConstants.KEY_R);
        boolean recording = c.computeOnClient(mc -> MacroServices.capture.isRecording());
        boolean[] held = new boolean[5];
        List<Function<Options, KeyMapping>> keys = List.of(o -> o.keyUp, o -> o.keyShift, o -> o.keyLeft, o -> o.keyJump, o -> o.keySprint);
        for (int t = 0; t < WALK_TICKS; t++) {
            boolean[] want = {
                    (t >= 10 && t < 110) || (t >= 120 && t < 180),           // forward
                    (t >= 70 && t < 110) || (t >= 112 && t < 114) || (t >= 117 && t < 119), // sneak (taps too)
                    t >= 120 && t < 150,                                      // strafe left
                    t >= 130 && t < 132,                                      // one jump
                    t >= 150 && t < 180};                                     // sprint
            for (int k = 0; k < want.length; k++) {
                if (want[k] && !held[k]) c.getInput().holdKey(keys.get(k));
                if (!want[k] && held[k]) c.getInput().releaseKey(keys.get(k));
                held[k] = want[k];
            }
            // hotbar keys: down for one tick (pressKey would wait a tick of its own)
            if (t == 184) c.getInput().holdKey(o -> o.keyHotbarSlots[1]);
            if (t == 185) c.getInput().releaseKey(o -> o.keyHotbarSlots[1]);
            if (t == 188) c.getInput().holdKey(o -> o.keyHotbarSlots[2]);
            if (t == 189) c.getInput().releaseKey(o -> o.keyHotbarSlots[2]);
            if (t == 192) c.getInput().holdKey(o -> o.keyHotbarSlots[0]);
            if (t == 193) c.getInput().releaseKey(o -> o.keyHotbarSlots[0]);
            float dyaw = 0, dpitch = 0;
            if (t >= 10 && t < 70) { dyaw = 3f; dpitch = 0.3f; }
            else if (t >= 70 && t < 110) { dyaw = -2f; dpitch = -0.3f; }
            else if (t >= 120 && t < 150) dyaw = 1.5f;
            else if (t >= 150 && t < 180) dyaw = (float) (2 * Math.sin((t - 150) / 5.0));
            turn(dyaw, dpitch, degPerPixel);
            c.waitTick();
        }
        releaseAll();
        c.waitTicks(5);
        Kit.combo(c, InputConstants.KEY_R);
        List<Tick> rec = recorded(c.computeOnClient(mc -> SmoothSampler.ticks()));
        boolean selected = c.computeOnClient(mc -> Services.selected != null);

        // Replay through the real key: P+S.
        home(0f, 20f);
        c.runOnClient(mc -> {
            mc.mouseHandler.grabMouse();
            mc.player.getInventory().setSelectedSlot(0);
            SmoothSampler.arm(Mode.PLAY, null);
        });
        Kit.combo(c, InputConstants.KEY_S);
        Boolean timelineMethod = null;
        boolean timelineSeen = false;
        StringBuilder activities = new StringBuilder();
        int limit = rec.size() + 20 * 30;
        for (int i = 0; i < limit && SmoothSampler.replaying(); i++) {
            Boolean tl = c.computeOnClient(mc -> timeline());
            if (tl != null) {
                timelineMethod = true;
                timelineSeen |= tl;
            }
            String act = c.computeOnClient(mc -> Services.executor instanceof ActionExecutor ae && ae.isRunning() ? ae.activity() : "");
            if (!act.isEmpty() && activities.indexOf(act) < 0 && activities.length() < 300) activities.append(act).append("; ");
            c.waitTick();
        }
        boolean finished = !SmoothSampler.replaying();
        List<Tick> all = c.computeOnClient(mc -> SmoothSampler.ticks());
        List<Render> frames = c.computeOnClient(mc -> SmoothSampler.frames());
        List<Tick> play = active(all);
        stopAll();
        writeCsv("s2-record.csv", rec);
        writeCsv("s2-play.csv", all);
        writeFrames("s3-frames.csv", frames);

        String setupNote = (recording ? "" : "P+R did not record; ") + (selected ? "" : "no program selected after P+R; ")
                + (rec.size() < WALK_TICKS ? "recording has only " + rec.size() + " ticks; " : "")
                + (degPerPixel > 0 ? "" : "mouse turning did not work, camera set with lookAt; ");
        Align al = align(rec, play);
        String alNote = "lag " + al.lag + " ticks, " + al.pairs + " of " + rec.size() + " ticks compared; replay ran "
                + play.size() + " ticks (recorded " + rec.size() + ")" + (finished ? "" : ", still running after the time limit");
        Checks.LOG.info("[SMOOTH] S2 {} {} activities: {}", setupNote, alNote, activities);
        final Boolean method = timelineMethod;
        final boolean seen = timelineSeen;

        check("SM2a", "P+S on a fresh recording replays it as a timeline (not waypoints)", () -> {
            Checks.expect(setupNote.isEmpty() || setupNote.startsWith("mouse"), setupNote);
            Checks.expect(method != null, "no timeline mode in this build (ActionExecutor has no isTimeline()); executor did: " + activities);
            Checks.expect(seen, "timeline mode was never on during the replay; executor did: " + activities);
        });
        check("SM2b", "replayed position stays within " + MAX_POS_ERROR + " block of the recording on every tick", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up replay with recording: " + alNote);
            Checks.expect(al.maxPos <= MAX_POS_ERROR, String.format("off by up to %.3f blocks (tick %d), mean %.3f, at the end %.3f; %s",
                    al.maxPos, al.maxPosAt, al.meanPos, al.endPos, alNote));
        });
        check("SM2c", "camera on every tick equals the recorded camera (±" + MAX_ANGLE_ERROR + "°)", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up: " + alNote);
            Checks.expect(al.maxYaw <= MAX_ANGLE_ERROR && al.maxPitch <= MAX_ANGLE_ERROR,
                    String.format("yaw off by up to %.2f° (tick %d), pitch by %.2f°; %s", al.maxYaw, al.maxYawAt, al.maxPitch, alNote));
        });
        check("SM2d", "sneaking on exactly the recorded ticks (incl. short taps)", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up: " + alNote);
            int m = mismatches(rec, play, al.lag, Tick::shift);
            Checks.expect(m == 0, "sneak differs on " + m + " ticks: rec " + pattern(rec, Tick::shift) + " / play "
                    + pattern(slice(play, al.lag, rec.size()), Tick::shift));
        });
        check("SM2e", "no stalls: never stands still where the recording was moving", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up: " + alNote);
            Checks.expect(al.stalls == 0, al.stalls + " ticks stopped or crawled (<50% speed) while the recording walked; first at tick "
                    + al.firstStall + "; " + alNote);
        });
        check("SM2f", "hotbar slot equal on every tick", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up: " + alNote);
            int m = mismatches(rec, play, al.lag, t -> t.slot() == 0, t -> t.slot() == 1, t -> t.slot() == 2);
            Checks.expect(m == 0, "slot differs on " + m + " ticks: rec " + slots(rec) + " / play " + slots(slice(play, al.lag, rec.size())));
        });
        check("SM2g", "sprinting on the recorded ticks (±1)", () -> {
            Checks.expect(al.pairs >= rec.size() * 0.9, "could not line up: " + alNote);
            int m = mismatches(rec, play, al.lag, Tick::sprinting);
            Checks.expect(m <= 2, "sprint differs on " + m + " ticks: rec " + pattern(rec, Tick::sprinting) + " / play "
                    + pattern(slice(play, al.lag, rec.size()), Tick::sprinting));
        });
        cameraFrames(all, frames);
    }

    /** Degrees the camera turns per pixel of mouse movement; 0 when the mouse does not turn it here. */
    private float calibrateMouse() {
        c.runOnClient(mc -> mc.mouseHandler.grabMouse());
        float before = c.computeOnClient(mc -> mc.player.getYRot());
        c.getInput().moveCursor(100, 0);
        c.waitTicks(3);
        float after = c.computeOnClient(mc -> mc.player.getYRot());
        float per = (after - before) / 100f;
        Checks.LOG.info("[SMOOTH] mouse: {} degrees per pixel", per);
        return Math.abs(per) < 1e-4 ? 0f : per;
    }

    /** Turns like a player: with the real mouse when it works here, else directly. */
    private void turn(float dyaw, float dpitch, float degPerPixel) {
        if (dyaw == 0 && dpitch == 0) return;
        if (degPerPixel != 0) {
            c.getInput().moveCursor(dyaw / degPerPixel, dpitch / Math.abs(degPerPixel));
        } else {
            float[] cur = c.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
            c.getInput().lookAt(cur[0] + dyaw, cur[1] + dpitch);
        }
    }

    /** S3: frames between two ticks show the camera part-way between the two ticks' angles. */
    private void cameraFrames(List<Tick> all, List<Render> frames) {
        Map<Long, Tick> byTick = new TreeMap<>();
        for (Tick t : all) if (t.active()) byTick.put(t.clientTick(), t);
        int eligible = 0, stepped = 0, off = 0;
        float worst = 0;
        String worstAt = "";
        java.util.Map<Long, Integer> perTick = new java.util.HashMap<>();
        for (Render f : frames) perTick.merge(f.clientTick(), 1, Integer::sum);
        for (Render f : frames) {
            Tick a = byTick.get(f.clientTick());
            Tick b = byTick.get(f.clientTick() + 1);
            if (a == null || b == null) continue;
            float d = wrap(b.yaw() - a.yaw());
            if (Math.abs(d) < 1f || f.partialTick() < 0.15f || f.partialTick() > 0.85f) continue;
            eligible++;
            float moved = wrap(f.yaw() - a.yaw());
            if (Math.abs(moved) < 0.1f * Math.abs(d)) stepped++;
            float expected = a.yaw() + d * f.partialTick();
            float err = Math.abs(wrap(f.yaw() - expected));
            if (err > 0.35f * Math.abs(d) + 0.2f) off++;
            if (err > worst) {
                worst = err;
                worstAt = String.format("tick %d pt %.2f: %.2f° want %.2f°", f.clientTick(), f.partialTick(), f.yaw(), expected);
            }
        }
        double fpt = perTick.isEmpty() ? 0 : frames.size() / (double) perTick.size();
        String stats = String.format("%d frames over %d ticks (%.1f per tick), %d between two turning ticks", frames.size(),
                perTick.size(), fpt, eligible);
        Checks.LOG.info("[SMOOTH] S3 {} stepped {} off {} worst {}", stats, stepped, off, worstAt);
        if (eligible < 15) {
            Checks.manual("SM3", "camera moves on every render frame between ticks",
                    "cannot judge here: too few frames between ticks (" + stats + "); check by eye in game");
            return;
        }
        final int e = eligible, s = stepped, o = off;
        final String w = worstAt;
        check("SM3", "camera moves on every render frame between ticks (no 20 Hz steps)", () -> {
            Checks.expect(s <= e / 10, s + " of " + e + " in-between frames still showed the tick-start camera (20 Hz steps); " + stats);
            Checks.expect(o <= e / 10, o + " of " + e + " in-between frames far from the glide between the two ticks (worst " + w + "); " + stats);
        });
    }

    // ---- S4 + S5: placing with a hotbar swap, survival and creative --------------------------------

    private static final BlockPos A = new BlockPos(0, Y, 2), B = new BlockPos(1, Y, 2), C = new BlockPos(-1, Y, 2);

    private void build() {
        TestWorld.clearArea();
        survival();
        giveBlocks();
        home(0f, 35f);
        List<BlockPos> watch = List.of(A, B, C);
        c.runOnClient(mc -> SmoothSampler.arm(Mode.RECORD, watch));
        Kit.combo(c, InputConstants.KEY_R);
        c.waitTicks(5);
        c.getInput().lookAt(A.below());
        c.waitTicks(3);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        c.waitTicks(6);
        c.getInput().lookAt(B.below());
        c.waitTicks(3);
        // swap and click in the same tick: key down, click (pressMouse ends the tick), key up
        c.getInput().holdKey(o -> o.keyHotbarSlots[2]);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        c.getInput().releaseKey(o -> o.keyHotbarSlots[2]);
        c.waitTicks(6);
        c.getInput().lookAt(C.below());
        c.waitTicks(3);
        c.getInput().holdKey(o -> o.keyHotbarSlots[0]);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        c.getInput().releaseKey(o -> o.keyHotbarSlots[0]);
        c.waitTicks(6);
        Kit.combo(c, InputConstants.KEY_R);
        List<Tick> rec = recorded(c.computeOnClient(mc -> SmoothSampler.ticks()));
        String recWorld = Kit.block(TestWorld.server, A) + "," + Kit.block(TestWorld.server, B) + "," + Kit.block(TestWorld.server, C);
        boolean recOk = recWorld.equals("minecraft:stone,minecraft:glass,minecraft:stone");
        Timing recT = timing(rec);
        Checks.LOG.info("[SMOOTH] S4/S5 recorded world {} timing {}", recWorld, recT);
        writeCsv("s5-record.csv", rec);

        // S5: survival, items in the hotbar.
        clearBuilt();
        giveBlocks();
        home(0f, 35f);
        Replay s5 = replay(watch, rec.size());
        writeCsv("s5-play.csv", s5.ticks);
        Timing playT = timing(s5.ticks);
        check("SM5a", "replay builds stone, glass, stone (swap happens before the click)", () -> {
            Checks.expect(recOk, "the recording itself placed " + recWorld + " (test input problem)");
            Checks.expect(s5.finished, "still running after the time limit: " + s5.activities);
            Checks.expect(s5.world.equals("minecraft:stone,minecraft:glass,minecraft:stone"), "built " + s5.world
                    + "; stop reason: " + s5.reason + "; executor did: " + s5.activities);
        });
        check("SM5b", "hotbar swap and its placement in the same tick, gaps as recorded", () -> {
            Checks.expect(recOk && recT.complete(), "recording incomplete: " + recWorld + " " + recT);
            Checks.expect(playT.complete(), "replay did not place all three: " + playT + "; built " + s5.world);
            Checks.expect(playT.swapB == playT.placeB, "glass placed on tick " + playT.placeB + " but slot 3 chosen on tick " + playT.swapB
                    + " (recorded both on tick " + recT.placeB + ")");
            Checks.expect(playT.swapC == playT.placeC, "last stone placed on tick " + playT.placeC + " but slot 1 chosen on tick " + playT.swapC);
            int g1 = playT.placeB - playT.placeA, g2 = playT.placeC - playT.placeB;
            int r1 = recT.placeB - recT.placeA, r2 = recT.placeC - recT.placeB;
            Checks.expect(Math.abs(g1 - r1) <= 1 && Math.abs(g2 - r2) <= 1,
                    "ticks between placements " + g1 + "/" + g2 + ", recorded " + r1 + "/" + r2);
        });

        // S4: creative with an empty inventory: blocks come from the creative inventory, no chest trips.
        clearBuilt();
        Kit.cmd(TestWorld.server, "clear @a");
        Kit.cmd(TestWorld.server, "gamemode creative @a");
        c.waitTicks(3);
        home(0f, 35f);
        c.runOnClient(mc -> mc.player.getAbilities().flying = false);
        Replay s4 = replay(watch, rec.size());
        writeCsv("s4-play.csv", s4.ticks);
        double far = 0;
        for (Tick t : s4.ticks) far = Math.max(far, Math.hypot(t.x() - 0.5, t.z() - 0.5));
        final double farthest = far;
        check("SM4", "creative, empty inventory: the build completes without chests", () -> {
            Checks.expect(recOk, "the recording itself placed " + recWorld + " (test input problem)");
            Checks.expect(s4.finished, "still running after the time limit: " + s4.activities);
            Checks.expect(s4.world.equals("minecraft:stone,minecraft:glass,minecraft:stone"), "built " + s4.world
                    + "; stop reason: " + s4.reason + "; executor did: " + s4.activities);
            Checks.expect(farthest <= 2.5, String.format("walked %.1f blocks away (to a chest?); executor did: %s", farthest, s4.activities));
        });
        survival();
    }

    private void giveBlocks() {
        Kit.cmd(TestWorld.server, "clear @a");
        Kit.cmd(TestWorld.server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        Kit.cmd(TestWorld.server, "item replace entity @a hotbar.2 with minecraft:glass 64");
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        c.waitTicks(3);
    }

    private void clearBuilt() {
        for (BlockPos p : List.of(A, B, C)) Kit.cmd(TestWorld.server, "setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:air");
        Kit.cmd(TestWorld.server, "kill @e[type=item]");
        c.waitTicks(2);
    }

    private record Replay(List<Tick> ticks, boolean finished, String world, String reason, String activities) {}

    /** P+S, waits until it is done, returns the sampled ticks while it ran. */
    private Replay replay(List<BlockPos> watch, int recordedTicks) {
        c.runOnClient(mc -> {
            mc.mouseHandler.grabMouse();
            SmoothSampler.arm(Mode.PLAY, watch);
        });
        Kit.clearMessages(c);
        Kit.combo(c, InputConstants.KEY_S);
        StringBuilder activities = new StringBuilder();
        int limit = recordedTicks + 20 * 30;
        for (int i = 0; i < limit && SmoothSampler.replaying(); i++) {
            String act = c.computeOnClient(mc -> Services.executor instanceof ActionExecutor ae && ae.isRunning() ? ae.activity() : "");
            if (!act.isEmpty() && activities.indexOf(act) < 0 && activities.length() < 300) activities.append(act).append("; ");
            c.waitTick();
        }
        boolean finished = !SmoothSampler.replaying();
        c.waitTicks(3);
        List<Tick> ticks = active(c.computeOnClient(mc -> SmoothSampler.ticks()));
        String reason = Services.executor == null ? "" : String.valueOf(Services.executor.lastStopReason());
        stopAll();
        String world = Kit.block(TestWorld.server, A) + "," + Kit.block(TestWorld.server, B) + "," + Kit.block(TestWorld.server, C);
        return new Replay(ticks, finished, world, reason + " " + Kit.messages(c), activities.toString());
    }

    /** First tick each block appeared, and when slot 3 / slot 1 were chosen before them. -1 = never. */
    private record Timing(int placeA, int placeB, int placeC, int swapB, int swapC) {
        boolean complete() { return placeA >= 0 && placeB >= 0 && placeC >= 0; }
    }

    private static Timing timing(List<Tick> ticks) {
        int a = -1, b = -1, cc = -1, sb = -1, sc = -1;
        for (int i = 0; i < ticks.size(); i++) {
            String[] w = ticks.get(i).watched().split(",");
            if (w.length < 3) continue;
            if (a < 0 && w[0].equals("stone")) a = i;
            if (b < 0 && w[1].equals("glass")) b = i;
            if (cc < 0 && w[2].equals("stone")) cc = i;
            if (sb < 0 && a >= 0 && ticks.get(i).slot() == 2) sb = i;
            if (sc < 0 && sb >= 0 && i > sb && ticks.get(i).slot() == 0) sc = i;
        }
        return new Timing(a, b, cc, sb, sc);
    }

    // ---- comparing --------------------------------------------------------------------------------

    /** Recorded ticks in frame order (one per recording frame). */
    private static List<Tick> recorded(List<Tick> all) {
        Map<Integer, Tick> byIndex = new TreeMap<>();
        for (Tick t : all) if (t.active() && t.index() >= 0) byIndex.put(t.index(), t);
        return new ArrayList<>(byIndex.values());
    }

    /** Replay ticks from the first one where the mod was replaying until the last one. */
    private static List<Tick> active(List<Tick> all) {
        int first = -1, last = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).active()) {
                if (first < 0) first = i;
                last = i;
            }
        }
        return first < 0 ? List.of() : new ArrayList<>(all.subList(first, last + 1));
    }

    private record Align(int lag, int pairs, double maxPos, int maxPosAt, double meanPos, double endPos,
                         float maxYaw, int maxYawAt, float maxPitch, int stalls, int firstStall) {}

    /** Finds the replay offset (0..100 ticks, e.g. a short walk to the start) that fits best, then measures. */
    private static Align align(List<Tick> rec, List<Tick> play) {
        int bestLag = 0;
        double bestErr = Double.MAX_VALUE;
        for (int lag = 0; lag <= Math.min(100, Math.max(0, play.size() - 1)); lag++) {
            int n = Math.min(rec.size(), play.size() - lag);
            if (n < rec.size() * 0.9) break;
            double sum = 0;
            for (int i = 0; i < n; i++) sum += dist(rec.get(i), play.get(i + lag));
            double err = sum / n;
            if (err < bestErr) {
                bestErr = err;
                bestLag = lag;
            }
        }
        int n = Math.max(0, Math.min(rec.size(), play.size() - bestLag));
        double maxPos = 0, sum = 0;
        int maxPosAt = -1, maxYawAt = -1, stalls = 0, firstStall = -1;
        float maxYaw = 0, maxPitch = 0;
        for (int i = 0; i < n; i++) {
            Tick r = rec.get(i), p = play.get(i + bestLag);
            double d = dist(r, p);
            sum += d;
            if (d > maxPos) {
                maxPos = d;
                maxPosAt = i;
            }
            float dy = Math.abs(wrap(r.yaw() - p.yaw()));
            if (dy > maxYaw) {
                maxYaw = dy;
                maxYawAt = i;
            }
            maxPitch = Math.max(maxPitch, Math.abs(r.pitch() - p.pitch()));
            if (i > 0) {
                double rs = Math.hypot(r.x() - rec.get(i - 1).x(), r.z() - rec.get(i - 1).z());
                Tick pp = play.get(i + bestLag - 1);
                double ps = Math.hypot(p.x() - pp.x(), p.z() - pp.z());
                if (rs > 0.05 && ps < 0.5 * rs) {
                    stalls++;
                    if (firstStall < 0) firstStall = i;
                }
            }
        }
        double end = n == 0 ? Double.NaN : dist(rec.get(rec.size() - 1), play.get(Math.min(play.size() - 1, rec.size() - 1 + bestLag)));
        return new Align(bestLag, n, maxPos, maxPosAt, n == 0 ? Double.NaN : sum / n, end, maxYaw, maxYawAt, maxPitch, stalls, firstStall);
    }

    private static double dist(Tick a, Tick b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float wrap(float deg) {
        float d = deg % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    @SafeVarargs
    private static int mismatches(List<Tick> rec, List<Tick> play, int lag, java.util.function.Predicate<Tick>... what) {
        int m = 0;
        for (int i = 0; i < rec.size(); i++) {
            int j = i + lag;
            for (var w : what) {
                boolean want = w.test(rec.get(i));
                boolean got = j < play.size() && w.test(play.get(j));
                if (want != got) {
                    m++;
                    break;
                }
            }
        }
        return m;
    }

    private static int count(List<Tick> ticks, java.util.function.Predicate<Tick> what) {
        int n = 0;
        for (Tick t : ticks) if (what.test(t)) n++;
        return n;
    }

    private static int runs(List<Tick> ticks, java.util.function.Predicate<Tick> what) {
        int n = 0;
        boolean prev = false;
        for (Tick t : ticks) {
            boolean v = what.test(t);
            if (v && !prev) n++;
            prev = v;
        }
        return n;
    }

    /** "....####..##" style picture, at most 220 ticks. */
    private static String pattern(List<Tick> ticks, java.util.function.Predicate<Tick> what) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(220, ticks.size()); i++) sb.append(what.test(ticks.get(i)) ? '#' : '.');
        return sb.toString();
    }

    private static String slots(List<Tick> ticks) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(220, ticks.size()); i++) sb.append(ticks.get(i).slot() + 1);
        return sb.toString();
    }

    private static List<Tick> slice(List<Tick> ticks, int from, int len) {
        if (from >= ticks.size()) return List.of();
        return ticks.subList(from, Math.min(ticks.size(), from + len));
    }

    /** ActionExecutor's timeline flag (lead's timeline mode), null when this build has none. */
    static Boolean timeline() {
        Object ex = Services.executor;
        if (ex == null) return null;
        for (String name : new String[]{"isTimeline", "isTimelineMode", "timelineMode", "timeline"}) {
            try {
                java.lang.reflect.Method m = ex.getClass().getMethod(name);
                if (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class) return (Boolean) m.invoke(ex);
            } catch (ReflectiveOperationException ignored) {
                // try the next name
            }
        }
        return null;
    }

    // ---- traces for debugging (uploaded with the CI logs) -----------------------------------------

    private static Path dir() throws IOException {
        Path d = FabricLoader.getInstance().getGameDir().resolve("smoothness");
        Files.createDirectories(d);
        return d;
    }

    private static void writeCsv(String name, List<Tick> ticks) {
        StringBuilder sb = new StringBuilder("index,clientTick,active,x,y,z,yaw,pitch,shift,crouching,slot,onGround,sprinting,watched\n");
        for (Tick t : ticks) {
            sb.append(t.index()).append(',').append(t.clientTick()).append(',').append(t.active()).append(',')
                    .append(String.format(java.util.Locale.ROOT, "%.4f,%.4f,%.4f,%.3f,%.3f", t.x(), t.y(), t.z(), t.yaw(), t.pitch()))
                    .append(',').append(t.shift()).append(',').append(t.crouching()).append(',').append(t.slot()).append(',')
                    .append(t.onGround()).append(',').append(t.sprinting()).append(',').append(t.watched().replace(',', ' ')).append('\n');
        }
        try {
            Files.writeString(dir().resolve(name), sb.toString());
        } catch (IOException e) {
            Checks.LOG.warn("could not write {}", name, e);
        }
    }

    private static void writeFrames(String name, List<Render> frames) {
        StringBuilder sb = new StringBuilder("clientTick,partialTick,yaw,pitch\n");
        for (Render f : frames) {
            sb.append(String.format(java.util.Locale.ROOT, "%d,%.4f,%.3f,%.3f\n", f.clientTick(), f.partialTick(), f.yaw(), f.pitch()));
        }
        try {
            Files.writeString(dir().resolve(name), sb.toString());
        } catch (IOException e) {
            Checks.LOG.warn("could not write {}", name, e);
        }
    }
}
