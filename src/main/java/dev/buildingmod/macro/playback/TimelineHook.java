package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Extension point for frame replay (raw playback and the executor's timeline/RAW segments). Each
 * smoothness workstream registers its own hook from its own init class via {@link TimelineHooks#register},
 * so nobody edits FrameDriver. All methods run at START_CLIENT_TICK; exceptions are caught per hook.
 *
 * @param recording the recording being replayed (may be null for executor RAW segments without one)
 * @param tick      index of {@code f} in {@code recording.frames()} (-1 when unknown)
 */
public interface TimelineHook {
    /** Before the frame is written (e.g. put the right item in the recorded slot, nudge aim). */
    default void beforeFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {}
    /** After keys/camera/slot are written (e.g. drift correction through the move vector). */
    default void afterFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {}
    /** Replay started (tick 0 comes next). */
    default void onStart(Minecraft mc, Recording recording) {}
    /** Replay stopped, paused or finished: release anything held. */
    default void onStop(Minecraft mc) {}
}
