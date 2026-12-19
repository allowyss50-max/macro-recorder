package dev.buildingmod.macro.coop.plan;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a program into shareable jobs: PlaceBlock, BreakBlock and UseOnBlock, in world coordinates.
 * Everything else (MoveTo, Command incl. teleports, UseItem, GuiClick, RawInput) is "personal": every member
 * does it for itself and it is never claimed.
 */
public final class ProgramJobs {
    private ProgramJobs() {}

    public static List<Job> of(MacroProgram program) {
        List<Job> out = new ArrayList<>();
        if (program == null || program.segments() == null) return out;
        for (int s = 0; s < program.segments().size(); s++) {
            Segment seg = program.segments().get(s);
            Placement pl = placement(program, s, seg);
            List<MacroAction> actions = seg.actions();
            for (int i = 0; i < actions.size(); i++) {
                Job j = job(seg.index(), i, actions.get(i), pl);
                if (j != null) out.add(j);
            }
        }
        return out;
    }

    static Placement placement(MacroProgram p, int s, Segment seg) {
        if (p.placements() != null && s < p.placements().size() && p.placements().get(s) != null) {
            return p.placements().get(s);
        }
        return new Placement(seg.recordedOrigin(), Rotation.NONE);
    }

    static Job job(int seg, int idx, MacroAction a, Placement pl) {
        return switch (a) {
            case MacroAction.PlaceBlock pb -> new Job(seg, idx, Job.Kind.PLACE, pos(pl.toWorld(pb.rel())),
                    pb.face() == null ? null : pos(pl.toWorld(pb.rel().relative(pb.face().getOpposite()))), pb.blockId());
            case MacroAction.BreakBlock bb -> new Job(seg, idx, Job.Kind.BREAK, pos(pl.toWorld(bb.rel())), null, bb.blockId());
            case MacroAction.UseOnBlock ub -> new Job(seg, idx, Job.Kind.USE, pos(pl.toWorld(ub.rel())), null, ub.itemId());
            default -> null;
        };
    }

    static Pos pos(BlockPos p) { return new Pos(p.getX(), p.getY(), p.getZ()); }
}
