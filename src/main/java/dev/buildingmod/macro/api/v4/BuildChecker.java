package dev.buildingmod.macro.api.v4;

import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.client.Minecraft;

/**
 * v4 (worker "check"): compares the world with {@link BuildRun#wanted} once a build finishes and makes a
 * fix program for wrong/missing blocks. The executor runs the fix (up to 2 passes when
 * Settings.autoFixBuild), then reports.
 */
public interface BuildChecker {
    /**
     * @param wrong     blocks that are wrong or missing (block id differs, or facing/axis/half/type differ)
     * @param notLoaded blocks in unloaded chunks (not checked)
     * @param fix       a program that fixes them, null if wrong == 0. One segment whose recordedOrigin and
     *                  placement origin are a REAL nearby world position (e.g. the first wrong block; the
     *                  executor walks to a segment's origin first, so never 0 0 0), Rotation.NONE, rel = pos -
     *                  origin, props already rotated; wrongly turned blocks get a BreakBlock before their
     *                  PlaceBlock. Name it "&lt;name&gt; (fixing)".
     * @param firstWrong "x y z" of one wrong block, "" if none
     */
    record Result(int checked, int wrong, int notLoaded, MacroProgram fix, String firstWrong) {}

    Result check(Minecraft mc, BuildRun run);

    /** Ending of a fix program's name (see {@link Result#fix}). */
    String FIX_SUFFIX = " (fixing)";

    /** True for a fix program made by the checker: it only holds the wrong blocks, never the whole build. */
    static boolean isFixProgram(MacroProgram p) {
        return p != null && p.name() != null && p.name().endsWith(FIX_SUFFIX);
    }
}
