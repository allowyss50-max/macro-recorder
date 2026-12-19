package dev.buildingmod.macro.api.modules;

import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.client.Minecraft;

/**
 * W2 executor. Runs a MacroProgram segment by segment, placement-transformed, `repetitions` times.
 * Each tick: safety.tick -> combat.tick -> (if nobody isHandling) next action step.
 * If knocked off course: navigator back to the expected position, then continue.
 */
public interface Executor {
    void start(Minecraft mc, MacroProgram program);
    void tick(Minecraft mc);
    void pause();
    void resume();
    void stop(Minecraft mc, String reason);
    boolean isRunning();
    boolean isPaused();
    /** 0..1 for the progress bar. */
    double progress();
    /** Last stop reason, shown on the HUD; "" if finished normally. */
    String lastStopReason();

    /**
     * v4 resume: start program and skip ahead to repetition rep, at the first step of (segment, index)
     * (index = action index in the segment; earlier steps of that repetition are skipped). clearing = the
     * area clearing was not finished yet, do it first. Default: a normal start.
     */
    default void startAt(Minecraft mc, MacroProgram program, int rep, int segment, int index, boolean clearing) {
        start(mc, program);
    }
}
