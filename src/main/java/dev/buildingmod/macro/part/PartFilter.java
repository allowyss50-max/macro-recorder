package dev.buildingmod.macro.part;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.exec.Plan;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * X4 logic: cut a program down to a part of its box, in WORLD positions (after the wand's move/rotate,
 * so the part is what the player sees in the preview). Block steps (place, break, right-click a block)
 * outside the part are dropped; everything else (walks, commands, GUI clicks, raw input) stays, so a
 * recording still does its trips. Segments are kept (also empty ones) so placements stay lined up.
 */
public final class PartFilter {
    private PartFilter() {}

    /** Inclusive world box. */
    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(BlockPos p) {
            return p.getX() >= minX && p.getX() <= maxX && p.getY() >= minY && p.getY() <= maxY
                    && p.getZ() >= minZ && p.getZ() <= maxZ;
        }

        public int sizeX() { return maxX - minX + 1; }
        public int sizeY() { return maxY - minY + 1; }
        public int sizeZ() { return maxZ - minZ + 1; }
    }

    /** World positions of every PlaceBlock (first repetition), in program order. */
    public static List<BlockPos> placed(MacroProgram p) {
        List<BlockPos> out = new ArrayList<>();
        if (p == null || p.segments() == null) return out;
        for (int s = 0; s < p.segments().size(); s++) {
            Placement pl = Plan.placementFor(p, s);
            List<MacroAction> actions = p.segments().get(s).actions();
            if (actions == null) continue;
            for (MacroAction a : actions) {
                if (a instanceof MacroAction.PlaceBlock pb) out.add(pl.toWorld(pb.rel()));
            }
        }
        return out;
    }

    /** Box around every placed block, null if the program places none. */
    public static Box boxOf(List<BlockPos> placed) {
        if (placed.isEmpty()) return null;
        int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE;
        int x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
        for (BlockPos b : placed) {
            x1 = Math.min(x1, b.getX());
            y1 = Math.min(y1, b.getY());
            z1 = Math.min(z1, b.getZ());
            x2 = Math.max(x2, b.getX());
            y2 = Math.max(y2, b.getY());
            z2 = Math.max(z2, b.getZ());
        }
        return new Box(x1, y1, z1, x2, y2, z2);
    }

    /** How many placed blocks lie in the part. */
    public static int count(List<BlockPos> placed, Box part) {
        int n = 0;
        for (BlockPos b : placed) if (part.contains(b)) n++;
        return n;
    }

    /** The program with only the block steps inside part; name gets the given suffix. */
    public static MacroProgram filter(MacroProgram p, Box part, String nameSuffix) {
        List<Segment> segs = new ArrayList<>(p.segments().size());
        List<Placement> pls = new ArrayList<>(p.segments().size());
        for (int s = 0; s < p.segments().size(); s++) {
            Segment seg = p.segments().get(s);
            Placement pl = Plan.placementFor(p, s);
            List<MacroAction> kept = new ArrayList<>();
            if (seg.actions() != null) {
                for (MacroAction a : seg.actions()) {
                    BlockPos rel = blockRel(a);
                    if (rel == null || part.contains(pl.toWorld(rel))) kept.add(a);
                }
            }
            segs.add(new Segment(seg.index(), seg.recordedOrigin(), seg.dimension(), List.copyOf(kept)));
            pls.add(pl);
        }
        return new MacroProgram(p.name() + nameSuffix, p.raw(), List.copyOf(segs), List.copyOf(pls), p.repetitions());
    }

    /** rel position of a block step, null for steps that are not about one block. */
    static BlockPos blockRel(MacroAction a) {
        return switch (a) {
            case MacroAction.PlaceBlock pb -> pb.rel();
            case MacroAction.BreakBlock bb -> bb.rel();
            case MacroAction.UseOnBlock ub -> ub.rel();
            default -> null;
        };
    }

    /** " (layers 3-5)", " (layer 4)", plus " (part)" when x or z is cut too. Layers counted from 1 at the bottom. */
    public static String suffix(Box whole, Box part) {
        int from = part.minY() - whole.minY() + 1, to = part.maxY() - whole.minY() + 1;
        boolean allLayers = part.minY() == whole.minY() && part.maxY() == whole.maxY();
        boolean cutSides = part.minX() != whole.minX() || part.maxX() != whole.maxX()
                || part.minZ() != whole.minZ() || part.maxZ() != whole.maxZ();
        StringBuilder sb = new StringBuilder();
        if (!allLayers) sb.append(from == to ? " (layer " + from + ")" : " (layers " + from + "-" + to + ")");
        if (cutSides) sb.append(" (part)");
        return sb.toString();
    }
}
