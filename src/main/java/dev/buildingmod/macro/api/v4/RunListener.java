package dev.buildingmod.macro.api.v4;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * v4: told about everything the executor does (resume saves progress, stats count blocks/time/money).
 * Register with {@code V4Services.listeners.add(...)}. Called on the client thread; must be cheap and
 * must not throw (the executor catches and logs, but a throwing listener loses its events).
 */
public interface RunListener {
    enum Start {
        /** A normal start (F7, queue, co-op). */
        NEW,
        /** Continued from a saved position (resume after a crash). */
        RESUMED,
        /** The automatic fix pass after the end-of-build check (same run, stats keep counting). */
        FIX_PASS
    }

    /** run = what the ORIGINAL program wants where (the same object for its fix passes). */
    default void started(Minecraft mc, MacroProgram program, BuildRun run, Start how) {}

    /** A step finished. index = action index in its segment (-1 = walk/clear/route steps the executor added). */
    default void stepDone(Minecraft mc, int repetition, int segment, int index, MacroAction action) {}

    /** The executor placed a block itself (not: it was already there). */
    default void blockPlaced(Minecraft mc, BlockPos pos, String blockId) {}

    /** The executor broke a block itself (clearing, obstacles, BreakBlock steps). */
    default void blockBroken(Minecraft mc, BlockPos pos, String blockId) {}

    /** The area clearing before the build starts (Settings.clearAreaFirst): breaks planned in this pass. */
    default void clearing(Minecraft mc, int plannedBreaks, int pass) {}

    /** Stopped before the end (reason is never empty; "Stopped by you" for F9). */
    default void stopped(Minecraft mc, String reason) {}

    /** Ran to the end, including fix passes. report = last end-of-build check, null if none ran. */
    default void finished(Minecraft mc, BuildReport report) {}
}
