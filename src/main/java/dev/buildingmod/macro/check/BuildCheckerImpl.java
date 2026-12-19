package dev.buildingmod.macro.check;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.v4.AreaMath;
import dev.buildingmod.macro.api.v4.BuildChecker;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.exec.Plan;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * X3: compares every block the build wants with the world and makes a fix program for the wrong and
 * missing ones (one segment whose origin is the first block to fix, no rotation, so the walk to the
 * segment start goes there). A block of the right kind
 * that is turned the wrong way gets a BreakBlock first, because placing on top of the same block does
 * nothing. Other wrong blocks only get a PlaceBlock: the executor mines whatever is in the way itself.
 */
public final class BuildCheckerImpl implements BuildChecker {
    /** Result of the last check (for the "Check my build" screen). */
    static volatile CheckLogic.Outcome lastOutcome;

    @Override
    public Result check(Minecraft mc, BuildRun run) {
        if (mc.level == null || run == null || !run.isBuild()) return new Result(0, 0, 0, null, "");
        CheckLogic.Outcome o = CheckLogic.compare(run.wanted, k -> worldId(mc, k));
        lastOutcome = o;
        if (o.wrong().isEmpty()) return new Result(o.checked(), 0, o.notLoaded(), null, "");
        MacroProgram fix = fixProgram(run.program, o.wrong());
        return new Result(o.checked(), o.wrong().size(), o.notLoaded(), fix, CheckLogic.pos(o.wrong().get(0).key()));
    }

    /** Block id with props at key, null if its chunk is not loaded. */
    static String worldId(Minecraft mc, long key) {
        BlockPos p = new BlockPos(AreaMath.x(key), AreaMath.y(key), AreaMath.z(key));
        if (!mc.level.isLoaded(p)) return null;
        return stateId(mc.level.getBlockState(p));
    }

    /** "minecraft:oak_stairs[facing=east,half=bottom,...]" for a state. */
    static String stateId(BlockState s) {
        String base = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
        String t = s.toString();
        int i = t.indexOf('[');
        return i < 0 ? base : BlockIds.withProps(base, BlockIds.props("x" + t.substring(i)));
    }

    /** The fix program: absolute positions, the recorded click face kept (rotated) where we know it. */
    static MacroProgram fixProgram(MacroProgram original, List<CheckLogic.Wrong> wrong) {
        Map<Long, Direction> faces = faces(original);
        List<MacroAction> actions = new ArrayList<>(wrong.size() * 2);
        // The executor first walks to the segment's origin: make that the first block to fix, not 0 0 0.
        BlockPos origin = wrong.isEmpty() ? BlockPos.ZERO : worldPos(wrong.get(0).key());
        int tick = 0;
        for (CheckLogic.Wrong w : wrong) {
            BlockPos rel = worldPos(w.key()).subtract(origin);
            if (w.turned()) actions.add(new MacroAction.BreakBlock(tick++, rel, BlockIds.baseId(w.found())));
            actions.add(new MacroAction.PlaceBlock(tick++, rel, w.wanted(), faces.get(w.key())));
        }
        String dim = "";
        String name = "fix" + BuildChecker.FIX_SUFFIX;
        if (original != null) {
            name = original.name() + BuildChecker.FIX_SUFFIX;
            if (original.segments() != null && !original.segments().isEmpty() && original.segments().get(0).dimension() != null) {
                dim = original.segments().get(0).dimension();
            }
        }
        Segment seg = new Segment(0, origin, dim, List.copyOf(actions));
        Recording raw = new Recording(name, System.currentTimeMillis(), List.of(), List.of(),
                origin.getX(), origin.getY(), origin.getZ());
        return new MacroProgram(name, raw, List.of(seg), List.of(new Placement(origin, Rotation.NONE)), 1);
    }

    private static BlockPos worldPos(long key) {
        return new BlockPos(AreaMath.x(key), AreaMath.y(key), AreaMath.z(key));
    }

    /** World key -> clicked face of the original PlaceBlock, rotated like the block. */
    private static Map<Long, Direction> faces(MacroProgram program) {
        Map<Long, Direction> out = new HashMap<>();
        if (program == null || program.segments() == null) return out;
        for (int s = 0; s < program.segments().size(); s++) {
            Placement pl = Plan.placementFor(program, s);
            List<MacroAction> actions = program.segments().get(s).actions();
            if (actions == null) continue;
            for (MacroAction a : actions) {
                if (!(a instanceof MacroAction.PlaceBlock pb) || pb.face() == null) continue;
                BlockPos w = pl.toWorld(pb.rel());
                out.put(AreaMath.key(w.getX(), w.getY(), w.getZ()), pl.rotation().rotate(pb.face()));
            }
        }
        return out;
    }
}
