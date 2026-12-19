package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure planning (no Minecraft runtime needed, unit-tested): flattens one repetition of a program
 * into steps. Every segment starts with a synthetic walk to its placement origin, so a segment moved
 * with the wand is reached first; right after a teleport that walk is usually zero blocks long.
 */
public final class Plan {
    private Plan() {}

    /** The steps of one repetition (repetition index is filled in by the caller). */
    public static List<Step> repetition(MacroProgram program, int rep) {
        List<Step> out = new ArrayList<>();
        List<Segment> segments = program.segments() == null ? List.of() : program.segments();
        for (int s = 0; s < segments.size(); s++) {
            Segment seg = segments.get(s);
            Placement pl = placementFor(program, s);
            List<MacroAction> actions = seg.actions() == null ? List.of() : seg.actions();
            int firstTick = actions.isEmpty() ? 0 : actions.get(0).tick();
            out.add(new Step(rep, s, -1, new MacroAction.MoveTo(firstTick, BlockPos.ZERO), pl, true));
            for (int i = 0; i < actions.size(); i++) out.add(new Step(rep, s, i, actions.get(i), pl, false));
        }
        return out;
    }

    /** The wand placement for segment s, or the recorded origin unrotated when none was chosen. */
    public static Placement placementFor(MacroProgram program, int s) {
        List<Placement> pls = program.placements();
        if (pls != null && s < pls.size() && pls.get(s) != null) return pls.get(s);
        return new Placement(program.segments().get(s).recordedOrigin(), Rotation.NONE);
    }

    /** Repetitions to run: the program's own value, else the setting; 0 or less = until stopped. */
    public static int repetitions(MacroProgram program, int settingDefault, boolean loop) {
        if (loop) return Integer.MAX_VALUE;
        int r = program.repetitions() > 0 ? program.repetitions() : settingDefault;
        return r <= 0 ? Integer.MAX_VALUE : r;
    }

    /** A RawInput frame with zero-length down[] and clicks[] is a WAIT tick: no keys, keep camera and slot. */
    public static boolean isWait(Frame f) {
        return f.down().length == 0 && f.clicks().length == 0;
    }

    /**
     * Co-op: which actions are shared work that only one member should do (claimed); everything else
     * (walking, commands, GUI clicks, using items, raw input) every member does for itself.
     */
    public static boolean isClaimable(MacroAction a) {
        return a instanceof MacroAction.PlaceBlock || a instanceof MacroAction.BreakBlock
                || a instanceof MacroAction.UseOnBlock;
    }

    /** Items the program needs beyond what is available (dry run). Sorted by id; empty = all there. */
    public static java.util.SortedMap<String, Integer> missing(java.util.Map<String, Integer> required,
                                                               java.util.Map<String, Integer> available) {
        java.util.SortedMap<String, Integer> out = new java.util.TreeMap<>();
        if (required == null) return out;
        for (var e : required.entrySet()) {
            int have = available == null ? 0 : available.getOrDefault(e.getKey(), 0);
            int need = e.getValue() == null ? 0 : e.getValue();
            if (need > have) out.put(e.getKey(), need - have);
        }
        return out;
    }

    /** "12 cobblestone, 3 oak_planks" (at most `max` entries, then "+N more"). */
    public static String describeMissing(java.util.SortedMap<String, Integer> missing, int max) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (var e : missing.entrySet()) {
            if (n == max) {
                sb.append(", +").append(missing.size() - max).append(" more");
                break;
            }
            if (n++ > 0) sb.append(", ");
            String id = e.getKey().startsWith("minecraft:") ? e.getKey().substring(10) : e.getKey();
            sb.append(e.getValue()).append(' ').append(id);
        }
        return sb.toString();
    }

    /** Extra yaw (degrees) for raw frames replayed in a rotated placement. */
    public static float yawOffset(Rotation r) {
        return switch (r) {
            case NONE -> 0f;
            case CLOCKWISE_90 -> 90f;
            case CLOCKWISE_180 -> 180f;
            case COUNTERCLOCKWISE_90 -> -90f;
        };
    }
}
