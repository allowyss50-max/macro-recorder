package dev.buildingmod.macro.api;

import net.minecraft.client.Minecraft;

/** Capture thread owns the implementation (capture/). */
public interface InputCapture {
    /** Begin a new recording (clears any in-progress one). Player must be in a world. */
    void start(Minecraft mc);
    /** Called every START_CLIENT_TICK by the entry point; adds a Frame while recording. */
    void onStartTick(Minecraft mc);
    /** Stop and return what was recorded (never null; may be empty). */
    Recording stop();
    /** Stop and discard. */
    void cancel();
    boolean isRecording();
    /** Ticks recorded so far, for the HUD. */
    int ticks();
}
