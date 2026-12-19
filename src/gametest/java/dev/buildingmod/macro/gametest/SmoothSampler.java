package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Ground truth for the smoothness tests ({@link SmoothnessTest}), measured from the game itself and
 * independent of what the mod stores: one {@link Tick} at the END of every client tick (state after
 * that tick's movement) and one {@link Render} at every render frame (what the camera shows).
 *
 * Only collects while armed ({@link #arm}); everything runs on the client thread, the test thread
 * reads the lists through computeOnClient.
 */
public final class SmoothSampler implements ClientModInitializer {
    public enum Mode { OFF, RECORD, PLAY }

    /** State after one client tick. index = recording frame index while recording, else ticks since arm. */
    public record Tick(int index, long clientTick, double x, double y, double z, float yaw, float pitch,
                       boolean shift, boolean crouching, int slot, boolean onGround, boolean sprinting,
                       String watched, boolean active) {}

    /** One rendered frame: the camera angles as drawn, and how far between two ticks it is (0..1). */
    public record Render(long clientTick, float partialTick, float yaw, float pitch) {}

    private static Mode mode = Mode.OFF;
    private static long clientTicks;
    private static int playIndex;
    private static final List<Tick> TICKS = new ArrayList<>();
    private static final List<Render> FRAMES = new ArrayList<>();
    /** Blocks whose id is written into every Tick (to see on which tick a block appeared). */
    private static final List<BlockPos> WATCH = new ArrayList<>();
    private static boolean registered;

    @Override
    public void onInitializeClient() {
        if (registered) return;
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SmoothSampler::endTick);
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath("macrorecorder-gametest", "smooth_sampler"), SmoothSampler::frame);
    }

    /** Starts a fresh sample run. Call on the client thread. */
    public static void arm(Mode m, List<BlockPos> watch) {
        TICKS.clear();
        FRAMES.clear();
        WATCH.clear();
        if (watch != null) WATCH.addAll(watch);
        playIndex = 0;
        mode = m;
    }

    public static void disarm() {
        mode = Mode.OFF;
    }

    public static List<Tick> ticks() { return List.copyOf(TICKS); }

    public static List<Render> frames() { return List.copyOf(FRAMES); }

    /** True while the mod replays something (raw playback or the executor). */
    public static boolean replaying() {
        return (MacroServices.playback != null && MacroServices.playback.isPlaying())
                || (Services.executor != null && Services.executor.isRunning());
    }

    private static void endTick(Minecraft mc) {
        clientTicks++;
        if (mode == Mode.OFF) return;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        int index;
        boolean active;
        if (mode == Mode.RECORD) {
            active = MacroServices.capture != null && MacroServices.capture.isRecording();
            index = active ? MacroServices.capture.ticks() - 1 : -1;
        } else {
            active = replaying();
            index = playIndex++;
        }
        StringBuilder watched = new StringBuilder();
        for (BlockPos b : WATCH) {
            if (!watched.isEmpty()) watched.append(',');
            watched.append(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(b).getBlock()).getPath());
        }
        TICKS.add(new Tick(index, clientTicks, p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(),
                p.isShiftKeyDown(), p.isCrouching(), p.getInventory().getSelectedSlot(), p.onGround(),
                p.isSprinting(), watched.toString(), active));
    }

    private static void frame(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (mode != Mode.PLAY) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        // What the camera draws: vanilla's Camera reads getViewYRot/getViewXRot(partialTick) each frame
        // (the camera fix overrides those; the real yRot/xRot only change on ticks).
        float pt = delta.getGameTimeDeltaPartialTick(false);
        FRAMES.add(new Render(clientTicks, pt, mc.player.getViewYRot(pt), mc.player.getViewXRot(pt)));
    }
}
