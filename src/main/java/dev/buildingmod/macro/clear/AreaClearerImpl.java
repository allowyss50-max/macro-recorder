package dev.buildingmod.macro.clear;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.v4.AreaClearer;
import dev.buildingmod.macro.api.v4.AreaMath;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.drill.DrillPicker;
import dev.buildingmod.macro.drill.McCells;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/** X5: Settings.clearAreaFirst. Plans the breaks with {@link ClearPlan}; the executor walks and breaks them. */
public final class AreaClearerImpl implements AreaClearer {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/clear");
    /** Bigger boxes are not cleared automatically (too slow to scan on the game thread). */
    static final long MAX_BOX = 500_000;

    /** Last plan, for the chat summary (ClearInit). */
    volatile int lastBlocks, lastDrillBreaks, lastSize = 1;

    @Override
    public List<BlockPos> plan(Minecraft mc, BuildRun run) {
        if (run == null || !run.isBuild() || mc.level == null || mc.player == null) return List.of();
        if (run.boxVolume() > MAX_BOX) {
            mc.player.sendSystemMessage(Component.literal("§e[Macro] The build is too big to clear automatically ("
                    + run.boxVolume() + " blocks in its box, max " + MAX_BOX + "). Building without clearing."));
            return List.of();
        }
        int size = 1;
        if (Settings.useSpecialTools && V4Services.breakTools != null) {
            try {
                size = V4Services.breakTools.biggestAreaSize(mc);
            } catch (RuntimeException | LinkageError e) {
                LOG.warn("Could not look for drills", e);
            }
        }
        int[] box = {run.minX, run.minY, run.minZ, run.maxX, run.maxY, run.maxZ};
        long t0 = System.nanoTime();
        ClearPlan.Result r = ClearPlan.plan(new McCells(mc.level), run.wanted, box, DrillPicker.standOn(mc.player), size);
        if (r == null) return null;
        lastBlocks = r.blocks();
        lastDrillBreaks = r.drillBreaks();
        lastSize = size;
        LOG.info("Clear plan: {} blocks, {} breaks ({} with a {}x drill) in {} ms", r.blocks(), r.breaks().size(),
                r.drillBreaks(), size, (System.nanoTime() - t0) / 1_000_000);
        List<BlockPos> out = new ArrayList<>(r.breaks().size());
        for (long c : r.breaks()) out.add(new BlockPos(AreaMath.x(c), AreaMath.y(c), AreaMath.z(c)));
        return out;
    }
}
