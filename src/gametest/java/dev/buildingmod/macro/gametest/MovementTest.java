package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.movement.MovementReplay;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Movement replay (HANDOFF T9, thread "Replay walking and jumping exactly"): records real key and
 * mouse input (walk, sprint, jump, strafe, turn, sneak; creative flight), plays it back and compares
 * the replayed path with the recorded one tick by tick. Results go into the same report as the
 * feature test (ids M1..M6).
 */
@SuppressWarnings("UnstableApiUsage")
public class MovementTest implements FabricClientGameTest {
    static final int Y = -60;
    /** Allowed distance from the recorded path at any tick (blocks). */
    static final double PATH_TOLERANCE = 0.1;
    /** Allowed difference between a replayed step and the recorded step in one tick: no jumps or snaps. */
    static final double STEP_TOLERANCE = 0.12;

    private ClientGameTestContext c;
    private TestServerContext server;

    /** One tick of a run: where the player was after the tick, and whether they were flying. */
    record Sample(Vec3 pos, boolean flying) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        c = context;
        dev.buildingmod.macro.api.Settings.offerResume = false;
        try {
            java.nio.file.Path seen = dev.buildingmod.macro.config.ConfigPaths.root().resolve("welcome_seen");
            java.nio.file.Files.createDirectories(seen.getParent());
            java.nio.file.Files.writeString(seen, "movement test");
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write welcome_seen", e);
        }
        try (TestSingleplayerContext sp = context.worldBuilder().create()) {
            server = sp.getServer();
            c.waitTicks(20);
            c.setScreen(() -> null);
            sp.getConnection().waitForChunksRender();
            Kit.cmd(server, "gamerule doMobSpawning false");
            Kit.cmd(server, "gamerule doDaylightCycle false");
            Kit.cmd(server, "time set day");
            Kit.cmd(server, "fill -40 " + Y + " -40 40 " + (Y + 20) + " 40 minecraft:air");
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "effect give @a minecraft:saturation infinite 1 true"); // sprinting needs food
            c.waitTicks(10);

            walkTests();
            flyTests();
        }
        Checks.write();
    }

    // ---- walking (survival) -------------------------------------------------------------------

    private void walkTests() {
        List<Sample> recorded = new ArrayList<>();
        Recording[] rec = new Recording[1];
        Checks.check("M1", "record walking: sprint, jump, strafe, turn, sneak", () -> {
            start(0.5, 0.5, 0f);
            c.runOnClient(mc -> MacroServices.capture.start(mc));
            hold(o -> o.keySprint);
            hold(o -> o.keyUp);
            for (int i = 0; i < 30; i++) {
                if (i == 8) hold(o -> o.keyJump);
                if (i == 10) release(o -> o.keyJump);
                if (i >= 12 && i < 28) c.getInput().moveCursor(12, 0); // turn while running
                tick(recorded);
            }
            release(o -> o.keySprint);
            hold(o -> o.keyLeft);
            for (int i = 0; i < 20; i++) {
                if (i == 5) hold(o -> o.keyJump);
                if (i == 6) release(o -> o.keyJump);
                tick(recorded);
            }
            release(o -> o.keyLeft);
            hold(o -> o.keyShift);
            for (int i = 0; i < 20; i++) tick(recorded);
            release(o -> o.keyShift);
            release(o -> o.keyUp);
            for (int i = 0; i < 15; i++) tick(recorded);
            rec[0] = c.computeOnClient(mc -> MacroServices.capture.stop());
            Checks.expect(rec[0] != null && rec[0].ticks() == recorded.size(),
                    "recording has " + (rec[0] == null ? 0 : rec[0].ticks()) + " ticks, sampled " + recorded.size());
            double moved = recorded.get(recorded.size() - 1).pos().distanceTo(recorded.get(0).pos());
            Checks.expect(moved > 8, "the test walk only moved " + fmt(moved) + " blocks");
        });
        if (rec[0] == null || recorded.isEmpty()) return;

        Checks.check("M2", "replay follows the recorded walk within 0.1 block every tick", () -> {
            start(0.5, 0.5, 0f);
            List<Sample> played = play(rec[0], null);
            comparePaths(recorded, played, PATH_TOLERANCE);
        });
        Checks.check("M3", "replay has no jumps or snaps (each step like the recorded step)", () -> {
            start(0.5, 0.5, 0f);
            List<Sample> played = play(rec[0], null);
            compareSteps(recorded, played, STEP_TOLERANCE);
        });
        Checks.check("M4", "real keyboard and mouse can't disturb the replay", () -> {
            start(0.5, 0.5, 0f);
            List<Sample> played = play(rec[0], i -> {
                if (i == 5) hold(o -> o.keyDown);   // pull back while it walks forward
                if (i == 6) hold(o -> o.keyRight);
                if (i >= 5 && i < 40) c.getInput().moveCursor(-25, 10);
                if (i == 40) {
                    release(o -> o.keyDown);
                    release(o -> o.keyRight);
                }
            });
            comparePaths(recorded, played, PATH_TOLERANCE);
        });
        Checks.check("M5", "started 0.5 block off: walks back onto the path gently, no snap", () -> {
            start(0.5 + 0.5, 0.5, 0f);
            List<Sample> played = play(rec[0], null);
            compareSteps(recorded, played, STEP_TOLERANCE);
            double end = played.get(played.size() - 1).pos().distanceTo(recorded.get(recorded.size() - 1).pos());
            Checks.expect(end <= PATH_TOLERANCE, "ended " + fmt(end) + " blocks from the recorded end");
            double half = played.get(played.size() / 2).pos().distanceTo(recorded.get(recorded.size() / 2).pos());
            Checks.expect(half < 0.3, "half way still " + fmt(half) + " blocks off the path");
        });
    }

    // ---- creative flight ----------------------------------------------------------------------

    private void flyTests() {
        List<Sample> recorded = new ArrayList<>();
        Recording[] rec = new Recording[1];
        Kit.cmd(server, "gamemode creative @a");
        c.waitTicks(5);
        Checks.check("M6", "record creative flight: double-tap jump, rise, fly, sink, land", () -> {
            start(0.5, 0.5, 90f);
            c.runOnClient(mc -> MacroServices.capture.start(mc));
            tick(recorded);
            hold(o -> o.keyJump); tick(recorded); release(o -> o.keyJump); tick(recorded);
            hold(o -> o.keyJump); tick(recorded); // second tap: flying
            for (int i = 0; i < 10; i++) tick(recorded); // rise
            release(o -> o.keyJump);
            hold(o -> o.keyUp);
            for (int i = 0; i < 25; i++) tick(recorded);
            hold(o -> o.keyShift);
            for (int i = 0; i < 6; i++) tick(recorded); // sink a little while flying on
            release(o -> o.keyShift);
            release(o -> o.keyUp);
            // double-tap again: stop flying and fall
            hold(o -> o.keyJump); tick(recorded); release(o -> o.keyJump); tick(recorded);
            hold(o -> o.keyJump); tick(recorded); release(o -> o.keyJump);
            for (int i = 0; i < 30; i++) tick(recorded);
            rec[0] = c.computeOnClient(mc -> MacroServices.capture.stop());
            boolean flew = recorded.stream().anyMatch(Sample::flying);
            Checks.expect(flew, "never flew while recording (double-tap jump did not work in the test)");
            Checks.expect(!recorded.get(recorded.size() - 1).flying(), "still flying at the end of the recording");
        });
        if (rec[0] == null || recorded.isEmpty()) return;
        Checks.check("M7", "replayed flight: flies and lands on the same ticks, same path", () -> {
            start(0.5, 0.5, 90f);
            List<Sample> played = play(rec[0], null);
            StringBuilder bad = new StringBuilder();
            for (int i = 0; i < Math.min(recorded.size(), played.size()); i++) {
                if (recorded.get(i).flying() != played.get(i).flying() && bad.length() < 200) {
                    bad.append(i).append(recorded.get(i).flying() ? ":should fly " : ":should not fly ");
                }
            }
            Checks.expect(bad.isEmpty(), "flight differs at ticks " + bad);
            comparePaths(recorded, played, PATH_TOLERANCE);
        });
    }

    // ---- helpers -------------------------------------------------------------------------------

    interface PerTick {
        void at(int tick);
    }

    /** Stands still at (x, Y, z) facing yaw, nothing held, not flying, not sprinting. */
    private void start(double x, double z, float yaw) {
        c.runOnClient(mc -> MacroServices.playback.stop(mc));
        for (Function<Options, KeyMapping> k : List.<Function<Options, KeyMapping>>of(o -> o.keyUp, o -> o.keyDown,
                o -> o.keyLeft, o -> o.keyRight, o -> o.keyJump, o -> o.keyShift, o -> o.keySprint)) {
            release(k);
        }
        Kit.cmd(server, "tp @a " + x + " " + Y + " " + z + " " + yaw + " 20");
        c.runOnClient(mc -> {
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            mc.player.setSprinting(false);
            mc.player.setDeltaMovement(Vec3.ZERO);
            mc.mouseHandler.grabMouse();
        });
        c.waitTicks(15);
    }

    private void tick(List<Sample> out) {
        c.waitTick();
        out.add(c.computeOnClient(mc -> new Sample(mc.player.position(), mc.player.getAbilities().flying)));
    }

    /** Plays the recording raw (the same FrameDriver path the executor's timeline uses) and samples every tick. */
    private List<Sample> play(Recording r, PerTick during) {
        List<Sample> out = new ArrayList<>();
        c.runOnClient(mc -> MacroServices.playback.start(mc, r, false));
        Checks.expect(c.computeOnClient(mc -> MacroServices.playback.isPlaying()), "playback did not start");
        for (int i = 0; i < r.ticks(); i++) {
            if (during != null) during.at(i);
            tick(out);
        }
        boolean grabbed = c.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed());
        c.runOnClient(mc -> MacroServices.playback.stop(mc));
        Checks.expect(grabbed, "mouse not grabbed: playback was paused the whole time");
        Checks.LOG.info("[movement] replay done, last drift error {}", fmt(c.computeOnClient(mc -> MovementReplay.INSTANCE.lastError())));
        return out;
    }

    private static void comparePaths(List<Sample> rec, List<Sample> play, double tol) {
        Checks.expect(play.size() == rec.size(), "replay sampled " + play.size() + " ticks, recording " + rec.size());
        double worst = 0;
        int worstAt = 0; // not -1: the failure text below reads rec.get(worstAt) even when the path is perfect
        for (int i = 0; i < rec.size(); i++) {
            double d = rec.get(i).pos().distanceTo(play.get(i).pos());
            if (d > worst) {
                worst = d;
                worstAt = i;
            }
        }
        Checks.LOG.info("[movement] worst path error {} at tick {}", fmt(worst), worstAt);
        if (worst <= tol) return;
        throw new AssertionError("off the recorded path by " + fmt(worst) + " blocks at tick " + worstAt
                + " (recorded " + str(rec.get(worstAt).pos()) + ", replayed " + str(play.get(worstAt).pos()) + ")");
    }

    private static void compareSteps(List<Sample> rec, List<Sample> play, double tol) {
        Checks.expect(play.size() == rec.size(), "replay sampled " + play.size() + " ticks, recording " + rec.size());
        double worst = 0;
        int worstAt = -1;
        for (int i = 1; i < rec.size(); i++) {
            Vec3 a = rec.get(i).pos().subtract(rec.get(i - 1).pos());
            Vec3 b = play.get(i).pos().subtract(play.get(i - 1).pos());
            double d = a.distanceTo(b);
            if (d > worst) {
                worst = d;
                worstAt = i;
            }
        }
        Checks.LOG.info("[movement] worst step difference {} at tick {}", fmt(worst), worstAt);
        Checks.expect(worst <= tol, "a replayed step differs from the recorded one by " + fmt(worst) + " blocks at tick " + worstAt);
    }

    private void hold(Function<Options, KeyMapping> k) {
        c.getInput().holdKey(k);
    }

    private void release(Function<Options, KeyMapping> k) {
        c.getInput().releaseKey(k);
    }

    private static String fmt(double d) {
        return String.format(java.util.Locale.ROOT, "%.3f", d);
    }

    private static String str(Vec3 v) {
        return String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f", v.x, v.y, v.z);
    }
}
