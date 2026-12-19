package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * TIMELINE MODE (pure planning, unit-tested). Playing a recording should look exactly like the
 * recording: so instead of walking waypoints and aiming at each block, the recorded frames are
 * replayed tick by tick (keys, camera, hotbar) through the executor's RAW path. Only what frames
 * cannot carry stays an action: chat commands (Command) and clicks in menus (GuiClick), inserted at
 * their recorded tick. Placements, breaks, uses and walking all happen through the replayed keys.
 *
 * Used only for a program that is exactly what the extractor makes of its recording (not edited,
 * cut to a part, moved/rotated with the wand, a schematic or a fix pass) and not in co-op; everything
 * else keeps the semantic plan ({@link Plan#repetition}).
 */
public final class Timeline {
    private Timeline() {}

    /**
     * True if {@code p} can be replayed as a timeline: it has frames, every segment runs where it was
     * recorded, and its segments match {@code fresh} (the extractor's output for p.raw()).
     */
    public static boolean eligible(MacroProgram p, List<Segment> fresh) {
        if (p == null || fresh == null) return false;
        Recording raw = p.raw();
        if (raw == null || raw.frames() == null || raw.frames().isEmpty()) return false;
        List<Segment> segs = p.segments();
        if (segs == null || segs.isEmpty() || segs.size() != fresh.size()) return false;
        for (int s = 0; s < segs.size(); s++) {
            Segment a = segs.get(s), b = fresh.get(s);
            if (!a.recordedOrigin().equals(b.recordedOrigin())) return false;
            List<MacroAction> x = a.actions() == null ? List.of() : a.actions();
            List<MacroAction> y = b.actions() == null ? List.of() : b.actions();
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) if (!sameAction(x.get(i), y.get(i))) return false;
            Placement pl = Plan.placementFor(p, s);
            if (!pl.origin().equals(a.recordedOrigin()) || pl.rotation() != Rotation.NONE) return false;
        }
        return true;
    }

    /** Equal, except RawInput compares tick and length (Frame holds arrays, so records never equal). */
    static boolean sameAction(MacroAction a, MacroAction b) {
        if (a instanceof MacroAction.RawInput ra && b instanceof MacroAction.RawInput rb) {
            int na = ra.frames() == null ? 0 : ra.frames().size();
            int nb = rb.frames() == null ? 0 : rb.frames().size();
            return ra.tick() == rb.tick() && na == nb;
        }
        return a.equals(b);
    }

    /**
     * Where a timeline step is in the semantic plan ({@link Plan#repetition}): the index of the first
     * action of its segment recorded at or after the step's first frame (actions.size() = the segment is
     * done). Used to continue a timeline run after a crash: frames can't start halfway, the semantic plan
     * can (it skips blocks that are already there).
     */
    public static int semanticIndex(MacroProgram p, Step step) {
        if (step == null || step.index() < 0 || p == null || p.segments() == null
                || step.segment() < 0 || step.segment() >= p.segments().size()) return 0;
        List<MacroAction> acts = p.segments().get(step.segment()).actions();
        if (acts == null) return 0;
        int from = step.action().tick();
        for (int i = 0; i < acts.size(); i++) if (acts.get(i).tick() >= from) return i;
        return acts.size();
    }

    /** The steps of one repetition in timeline mode. */
    public static List<Step> repetition(MacroProgram p, int rep) {
        List<Frame> frames = p.raw().frames();
        int n = frames.size();
        List<Segment> segs = p.segments();
        int[] begin = new int[segs.size() + 1];
        begin[segs.size()] = n;
        for (int s = 0; s < segs.size(); s++) {
            int b;
            if (s == 0) {
                b = 0;
            } else {
                MacroAction.Command tp = lastTeleport(segs.get(s - 1));
                List<MacroAction> acts = segs.get(s).actions();
                b = tp != null ? tp.tick() + 1 : acts == null || acts.isEmpty() ? begin[s - 1] : acts.get(0).tick();
            }
            begin[s] = clamp(Math.max(b, s == 0 ? 0 : begin[s - 1]), n);
        }
        List<Step> out = new ArrayList<>();
        for (int s = 0; s < segs.size(); s++) {
            Placement pl = Plan.placementFor(p, s);
            int end = Math.max(begin[s], begin[s + 1]);
            out.add(new Step(rep, s, -1, new MacroAction.MoveTo(begin[s], BlockPos.ZERO), pl, true));
            int idx = 0;
            int t = begin[s];
            List<MacroAction> acts = segs.get(s).actions() == null ? List.of() : segs.get(s).actions();
            for (MacroAction a : acts) {
                if (!(a instanceof MacroAction.Command) && !(a instanceof MacroAction.GuiClick)) continue;
                int at = clamp(Math.max(a.tick(), t), end);
                if (at > t) out.add(new Step(rep, s, idx++, chunk(frames, t, at), pl, false));
                t = at;
                out.add(new Step(rep, s, idx++, a, pl, false));
                if (a instanceof MacroAction.Command c && c.teleports()) t = end; // next segment goes on after the jump
            }
            if (t < end) out.add(new Step(rep, s, idx, chunk(frames, t, end), pl, false));
        }
        return out;
    }

    /**
     * True if a recording made in creative breaks blocks and is now played in survival. In creative one
     * click breaks a block at once; in survival the same click only starts mining (seconds by hand, longer
     * with no tool), so replaying the frames would leave those blocks standing. Such a run uses the semantic
     * plan, which mines each block until it is gone (with the right tool). Old recordings without the
     * game mode in their frames keep the timeline.
     */
    public static boolean breaksNeedSurvivalMining(MacroProgram p, boolean creativeNow) {
        if (creativeNow || p == null || p.raw() == null || p.raw().frames() == null) return false;
        boolean recordedInCreative = false;
        for (Frame f : p.raw().frames()) {
            if (f.is(Frame.CREATIVE)) {
                recordedInCreative = true;
                break;
            }
        }
        if (!recordedInCreative || p.segments() == null) return false;
        for (Segment s : p.segments()) {
            if (s.actions() == null) continue;
            for (MacroAction a : s.actions()) if (a instanceof MacroAction.BreakBlock) return true;
        }
        return false;
    }

    /** True if no key is held or pressed in any frame (e.g. the recording had a menu or chat open). */
    public static boolean idle(MacroAction.RawInput r) {
        if (r.frames() == null) return true;
        for (Frame f : r.frames()) {
            for (boolean d : f.down()) if (d) return false;
            for (int c : f.clicks()) if (c > 0) return false;
        }
        return true;
    }

    private static MacroAction.RawInput chunk(List<Frame> frames, int from, int to) {
        return new MacroAction.RawInput(from, List.copyOf(frames.subList(from, to)));
    }

    private static MacroAction.Command lastTeleport(Segment seg) {
        if (seg.actions() == null) return null;
        for (int i = seg.actions().size() - 1; i >= 0; i--) {
            if (seg.actions().get(i) instanceof MacroAction.Command c && c.teleports()) return c;
        }
        return null;
    }

    private static int clamp(int v, int n) { return Math.max(0, Math.min(v, n)); }
}
