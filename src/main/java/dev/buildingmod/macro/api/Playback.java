package dev.buildingmod.macro.api;

import net.minecraft.client.Minecraft;

/** Playback thread owns the implementation (playback/). */
public interface Playback {
    void start(Minecraft mc, Recording recording, boolean loop);
    /** Called every START_CLIENT_TICK by the entry point; applies the next Frame while playing. */
    void onStartTick(Minecraft mc);
    /** Stop and release every tracked key (setDown(false), clickCount 0). */
    void stop(Minecraft mc);
    boolean isPlaying();
    void setLoop(boolean loop);
    boolean isLoop();
    /** Index of the next frame to play, for the HUD. */
    int position();
}
