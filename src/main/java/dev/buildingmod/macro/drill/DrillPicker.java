package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.v4.AreaMath;
import dev.buildingmod.macro.api.v4.BreakToolPicker;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.safety.ToolGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * X1: holds a drill (3x3x3 / 5x5x5) or an instamine tool when it is safe and useful. A drill is only used
 * when no block of its cube is protected ({@link BreakRules}); otherwise the executor's normal tool logic
 * runs and the drill is put away.
 */
public final class DrillPicker implements BreakToolPicker {

    @Override
    public boolean holdFor(Minecraft mc, BuildRun run, BlockPos target, boolean clearing) {
        LocalPlayer p = mc.player;
        if (!Settings.useSpecialTools || p == null || mc.level == null || target == null) return false;
        List<DrillChoice.Option> options = new ArrayList<>();
        for (SpecialTools.Found f : SpecialTools.inInventory(p.getInventory())) {
            if (!ToolGuard.isUsable(f.stack())) continue; // nearly broken: keep it for the repair logic
            if (!f.tool().isArea() && !f.tool().instamine()) continue;
            options.add(new DrillChoice.Option(f.slot(), f.tool().size(), f.tool().instamine()));
        }
        if (options.isEmpty()) return false;

        McCells cells = new McCells(mc.level);
        long t = AreaMath.key(target.getX(), target.getY(), target.getZ());
        LongPredicate prot = BreakRules.predicate(cells, job(p, run, t, clearing));
        int slot = DrillChoice.pick(options,
                size -> AreaMath.safe(t, size, prot),
                size -> {
                    int n = 0;
                    for (long c : AreaMath.cube(t, size)) if (cells.loaded(c) && !cells.air(c)) n++;
                    return n;
                });
        if (slot < 0) return false;
        SpecialTools.hold(mc, slot);
        return true;
    }

    /** The protection rules for one break (also used by the area clearer). */
    public static BreakRules.Job job(LocalPlayer p, BuildRun run, long target, boolean clearing) {
        Map<Long, String> wanted = run == null ? Map.of() : run.wanted;
        int[] box = run == null ? null : new int[]{run.minX, run.minY, run.minZ, run.maxX, run.maxY, run.maxZ};
        return new BreakRules.Job(wanted, box, standOn(p), target, clearing);
    }

    /** The blocks the player is standing on (the one below the feet and the one that holds them up). */
    public static Set<Long> standOn(LocalPlayer p) {
        if (p == null) return Set.of();
        BlockPos below = p.blockPosition().below();
        BlockPos on = p.getOnPos();
        Set<Long> out = new HashSet<>();
        out.add(AreaMath.key(below.getX(), below.getY(), below.getZ()));
        out.add(AreaMath.key(on.getX(), on.getY(), on.getZ()));
        return out;
    }

    @Override
    public boolean isAreaTool(ItemStack stack) {
        return SpecialTools.isArea(stack);
    }

    @Override
    public int biggestAreaSize(Minecraft mc) {
        if (mc.player == null || !Settings.useSpecialTools) return 1;
        int best = 1;
        for (SpecialTools.Found f : SpecialTools.inInventory(mc.player.getInventory())) {
            if (ToolGuard.isUsable(f.stack())) best = Math.max(best, f.tool().size());
        }
        return best;
    }

    @Override
    public void putAwayAreaTool(Minecraft mc) {
        if (mc.player != null) SpecialTools.putAwayAreaTool(mc.player.getInventory());
    }
}
