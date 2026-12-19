package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Smooth camera during playback, in the real game: while a recording plays, the angles the camera
 * reads (getViewYRot/getViewXRot at a render frame's partial tick) move a little every frame between
 * the recorded ticks instead of jumping once a tick, and the real angles at tick time are exactly the
 * recorded ones (no lag; movement and block targeting unchanged). Unit-level FPS checks: CameraStateTest.
 */
@SuppressWarnings("UnstableApiUsage")
public class CameraTest implements FabricClientGameTest {
    private static final int FRAMES = 80;
    private static final float YAW_PER_TICK = 6f, PITCH_PER_TICK = 0.5f;

    @Override
    public void runTest(ClientGameTestContext context) {
        dev.buildingmod.macro.api.Settings.offerResume = false;
        try {
            java.nio.file.Path seen = dev.buildingmod.macro.config.ConfigPaths.root().resolve("welcome_seen");
            java.nio.file.Files.createDirectories(seen.getParent());
            java.nio.file.Files.writeString(seen, "camera test");
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write welcome_seen", e);
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(20);
            context.setScreen(() -> null);
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            // A recording that only turns: yaw +6 and pitch +0.5 per tick, past 360 (yaw is not wrapped).
            String key = context.computeOnClient(mc -> mc.options.keyUp.getName());
            List<Frame> frames = new ArrayList<>();
            for (int i = 0; i < FRAMES; i++) {
                frames.add(new Frame(200f + YAW_PER_TICK * i, -20f + PITCH_PER_TICK * i, 0,
                        new boolean[] {false}, new int[] {0}));
            }
            Recording rec = new Recording("camera_test", System.currentTimeMillis(), List.of(key), frames, 0, 0, 0);

            context.runOnClient(mc -> MacroServices.playback.start(mc, rec, false));
            context.waitTicks(3);
            int checked = 0;
            for (int n = 0; n < 30; n++) {
                String err = context.computeOnClient(mc -> {
                    if (!MacroServices.playback.isPlaying()) return "playback stopped early";
                    int k = MacroServices.playback.position() - 1; // frame applied this tick
                    if (k < 0 || k + 1 >= FRAMES) return null;
                    if (MacroServices.playback instanceof dev.buildingmod.macro.playback.PlaybackEngine pe && pe.isPaused()) {
                        return "playback is paused (mouse not grabbed?)";
                    }
                    var p = mc.player;
                    Frame f = frames.get(k), next = frames.get(k + 1);
                    if (p.getYRot() != f.yaw() || p.getXRot() != f.pitch()) {
                        return String.format(Locale.ROOT, "tick %d: real angles %.3f/%.3f, recorded %.3f/%.3f",
                                k, p.getYRot(), p.getXRot(), f.yaw(), f.pitch());
                    }
                    if (p.getViewYRot(1f) != f.yaw() || p.getViewXRot(1f) != f.pitch()) {
                        return "tick " + k + ": tick-time view (partial 1.0) is not the exact recorded angle";
                    }
                    // Ten render frames through this tick: each moves by a tenth of the tick's turn.
                    float prevY = Float.NaN, prevP = Float.NaN;
                    for (int i = 0; i < 10; i++) {
                        float t = i / 10f;
                        float vy = p.getViewYRot(t), vp = p.getViewXRot(t);
                        float wy = f.yaw() + (next.yaw() - f.yaw()) * t, wp = f.pitch() + (next.pitch() - f.pitch()) * t;
                        if (Math.abs(vy - wy) > 1e-3 || Math.abs(vp - wp) > 1e-3) {
                            return String.format(Locale.ROOT, "tick %d partial %.1f: view %.3f/%.3f, want %.3f/%.3f",
                                    k, t, vy, vp, wy, wp);
                        }
                        if (!Float.isNaN(prevY)) {
                            float dy = vy - prevY, dp = vp - prevP;
                            if (Math.abs(dy - YAW_PER_TICK / 10) > 1e-3 || Math.abs(dp - PITCH_PER_TICK / 10) > 1e-3) {
                                return String.format(Locale.ROOT, "tick %d: per-frame step %.4f/%.4f, want %.4f/%.4f",
                                        k, dy, dp, YAW_PER_TICK / 10, PITCH_PER_TICK / 10);
                            }
                        }
                        prevY = vy;
                        prevP = vp;
                    }
                    return "";
                });
                if (err != null && !err.isEmpty()) throw new AssertionError("Camera: " + err);
                if (err != null) checked++;
                context.waitTick();
            }
            if (checked < 10) throw new AssertionError("Camera: only " + checked + " ticks measured");

            // Stopped: the view is the player's own again (mouse works normally).
            context.runOnClient(mc -> MacroServices.playback.stop(mc));
            context.waitTicks(2);
            String after = context.computeOnClient(mc -> mc.player.getViewYRot(0.5f) == mc.player.getYRot()
                    ? "" : "view still overridden after stop");
            if (!after.isEmpty()) throw new AssertionError("Camera: " + after);
        }
    }
}
