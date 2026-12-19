package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Pure edits on a {@link MacroProgram}. Every method returns a NEW program; segments are re-indexed
 * and the placements list is kept the same length as the segments (missing ones = recorded origin).
 * Action ranges are inclusive [from, to] inside one segment.
 */
public final class ProgramEdits {
    private ProgramEdits() {}

    public enum Axis { X, Z }

    // ------------------------------------------------------------------ helpers

    static Placement placementFor(MacroProgram p, int i) {
        List<Placement> ps = p.placements();
        if (ps != null && i < ps.size() && ps.get(i) != null) return ps.get(i);
        return new Placement(p.segments().get(i).recordedOrigin(), Rotation.NONE);
    }

    static List<Placement> placements(MacroProgram p) {
        List<Placement> out = new ArrayList<>();
        for (int i = 0; i < p.segments().size(); i++) out.add(placementFor(p, i));
        return out;
    }

    /** Rebuilds a program from segment/placement lists (re-indexes segments). */
    static MacroProgram build(MacroProgram base, List<Segment> segs, List<Placement> pls) {
        List<Segment> out = new ArrayList<>(segs.size());
        for (int i = 0; i < segs.size(); i++) {
            Segment s = segs.get(i);
            out.add(new Segment(i, s.recordedOrigin(), s.dimension(), List.copyOf(s.actions())));
        }
        return new MacroProgram(base.name(), base.raw(), List.copyOf(out), List.copyOf(pls), base.repetitions());
    }

    static List<MacroAction> actions(MacroProgram p, int seg) {
        List<MacroAction> a = p.segments().get(seg).actions();
        return new ArrayList<>(a == null ? List.of() : a);
    }

    static MacroProgram withActions(MacroProgram p, int seg, List<MacroAction> actions) {
        List<Segment> segs = new ArrayList<>(p.segments());
        Segment s = segs.get(seg);
        segs.set(seg, new Segment(s.index(), s.recordedOrigin(), s.dimension(), actions));
        return build(p, segs, placements(p));
    }

    static void checkRange(MacroProgram p, int seg, int from, int to) {
        int n = p.segments().get(seg).actions().size();
        if (from < 0 || to < from || to >= n) {
            throw new IllegalArgumentException("Actions " + (from + 1) + "-" + (to + 1) + " don't exist (segment has " + n + ")");
        }
    }

    /** Position an action touches, or null. */
    public static BlockPos relOf(MacroAction a) {
        return switch (a) {
            case MacroAction.MoveTo m -> m.rel();
            case MacroAction.PlaceBlock b -> b.rel();
            case MacroAction.BreakBlock b -> b.rel();
            case MacroAction.UseOnBlock u -> u.rel();
            default -> null;
        };
    }

    /** Same action with a different position (non-positional actions are returned unchanged). */
    static MacroAction withRel(MacroAction a, BlockPos rel) {
        return switch (a) {
            case MacroAction.MoveTo m -> new MacroAction.MoveTo(m.tick(), rel);
            case MacroAction.PlaceBlock b -> new MacroAction.PlaceBlock(b.tick(), rel, b.blockId(), b.face());
            case MacroAction.BreakBlock b -> new MacroAction.BreakBlock(b.tick(), rel, b.blockId());
            case MacroAction.UseOnBlock u -> new MacroAction.UseOnBlock(u.tick(), rel, u.face(), u.itemId());
            default -> a;
        };
    }

    static MacroAction withFace(MacroAction a, UnaryOperator<Direction> f) {
        return switch (a) {
            case MacroAction.PlaceBlock b -> new MacroAction.PlaceBlock(b.tick(), b.rel(), turnedId(b.blockId(), f), b.face() == null ? null : f.apply(b.face()));
            case MacroAction.UseOnBlock u -> new MacroAction.UseOnBlock(u.tick(), u.rel(), u.face() == null ? null : f.apply(u.face()), u.itemId());
            default -> a;
        };
    }

    /** Block id with its facing/axis props turned or mirrored like the positions ("oak_stairs[facing=south]"). */
    static String turnedId(String blockId, UnaryOperator<Direction> f) {
        if (blockId == null) return null;
        Map<String, String> props = BlockIds.props(blockId);
        if (props.isEmpty()) return blockId;
        Map<String, String> out = new LinkedHashMap<>(props);
        String facing = props.get("facing");
        for (Direction d : Direction.values()) {
            if (d.getAxis().isHorizontal() && d.name().toLowerCase(java.util.Locale.ROOT).equals(facing))
                out.put("facing", f.apply(d).name().toLowerCase(java.util.Locale.ROOT));
        }
        String axis = props.get("axis");
        if ("x".equals(axis)) out.put("axis", f.apply(Direction.EAST).getAxis().getName());
        else if ("z".equals(axis)) out.put("axis", f.apply(Direction.SOUTH).getAxis().getName());
        return BlockIds.withProps(BlockIds.baseId(blockId), out);
    }

    static MacroAction withYaw(MacroAction a, UnaryOperator<Float> yaw) {
        if (!(a instanceof MacroAction.RawInput r) || r.frames() == null) return a;
        List<Frame> fs = new ArrayList<>(r.frames().size());
        for (Frame f : r.frames()) {
            float[] look = null;
            if (f.lookCount() > 0) { // sub-tick camera samples turn with the frame
                look = f.look().clone();
                for (int i = 0; i + 2 < look.length; i += 3) look[i + 1] = yaw.apply(look[i + 1]);
            }
            // pos is a world position of the original walk: it no longer matches a turned path, so drop it
            fs.add(new Frame(yaw.apply(f.yaw()), f.pitch(), f.hotbarSlot(), f.down(), f.clicks(), look, null, f.flags()));
        }
        return new MacroAction.RawInput(r.tick(), fs);
    }

    // ------------------------------------------------------------------ actions

    public static MacroProgram delete(MacroProgram p, int seg, int from, int to) {
        checkRange(p, seg, from, to);
        List<MacroAction> a = actions(p, seg);
        a.subList(from, to + 1).clear();
        return withActions(p, seg, a);
    }

    /** Inserts at index `at` (0 = first, size = append). */
    public static MacroProgram insert(MacroProgram p, int seg, int at, List<MacroAction> add) {
        List<MacroAction> a = actions(p, seg);
        if (at < 0 || at > a.size()) throw new IllegalArgumentException("Can't insert at " + (at + 1));
        a.addAll(at, add);
        return withActions(p, seg, a);
    }

    public static MacroProgram replace(MacroProgram p, int seg, int idx, MacroAction action) {
        checkRange(p, seg, idx, idx);
        List<MacroAction> a = actions(p, seg);
        a.set(idx, action);
        return withActions(p, seg, a);
    }

    /** Moves the range by delta places (negative = up). Clamped to the segment. */
    public static MacroProgram move(MacroProgram p, int seg, int from, int to, int delta) {
        checkRange(p, seg, from, to);
        List<MacroAction> a = actions(p, seg);
        List<MacroAction> block = new ArrayList<>(a.subList(from, to + 1));
        a.subList(from, to + 1).clear();
        int at = Math.max(0, Math.min(a.size(), from + delta));
        a.addAll(at, block);
        return withActions(p, seg, a);
    }

    public static MacroProgram duplicate(MacroProgram p, int seg, int from, int to) {
        return repeat(p, seg, from, to, 2, 0, 0, 0);
    }

    /**
     * Makes the range happen `times` times in total; copy k is shifted by k*(dx,dy,dz).
     * E.g. one recorded row of blocks + repeat 10 with dy=1 = a wall 10 high.
     */
    public static MacroProgram repeat(MacroProgram p, int seg, int from, int to, int times, int dx, int dy, int dz) {
        checkRange(p, seg, from, to);
        if (times < 1 || times > 1000) throw new IllegalArgumentException("Times must be 1-1000");
        List<MacroAction> a = actions(p, seg);
        List<MacroAction> block = new ArrayList<>(a.subList(from, to + 1));
        List<MacroAction> copies = new ArrayList<>();
        for (int k = 1; k < times; k++) {
            for (MacroAction act : block) {
                BlockPos r = relOf(act);
                copies.add(r == null ? act : withRel(act, r.offset(dx * k, dy * k, dz * k)));
            }
        }
        a.addAll(to + 1, copies);
        return withActions(p, seg, a);
    }

    /** Shifts the positions of the range by (dx,dy,dz). */
    public static MacroProgram shift(MacroProgram p, int seg, int from, int to, int dx, int dy, int dz) {
        checkRange(p, seg, from, to);
        List<MacroAction> a = actions(p, seg);
        for (int i = from; i <= to; i++) {
            BlockPos r = relOf(a.get(i));
            if (r != null) a.set(i, withRel(a.get(i), r.offset(dx, dy, dz)));
        }
        return withActions(p, seg, a);
    }

    public static MacroProgram reverse(MacroProgram p, int seg, int from, int to) {
        checkRange(p, seg, from, to);
        List<MacroAction> a = actions(p, seg);
        Collections.reverse(a.subList(from, to + 1));
        return withActions(p, seg, a);
    }

    /** Mirrors the whole segment in its own frame (positions, faces and raw camera yaw). */
    public static MacroProgram mirror(MacroProgram p, int seg, Axis axis) {
        List<MacroAction> a = actions(p, seg);
        for (int i = 0; i < a.size(); i++) {
            MacroAction act = a.get(i);
            BlockPos r = relOf(act);
            if (r != null) act = withRel(act, axis == Axis.X ? new BlockPos(-r.getX(), r.getY(), r.getZ())
                    : new BlockPos(r.getX(), r.getY(), -r.getZ()));
            Direction.Axis flip = axis == Axis.X ? Direction.Axis.X : Direction.Axis.Z;
            act = withFace(act, d -> d.getAxis() == flip ? d.getOpposite() : d);
            act = withYaw(act, y -> axis == Axis.X ? -y : 180f - y);
            a.set(i, act);
        }
        return withActions(p, seg, a);
    }

    /** Bakes a rotation into the segment's actions (unlike the wand, which rotates the placement). */
    public static MacroProgram rotate(MacroProgram p, int seg, Rotation rot) {
        List<MacroAction> a = actions(p, seg);
        float off = switch (rot) {
            case NONE -> 0f;
            case CLOCKWISE_90 -> 90f;
            case CLOCKWISE_180 -> 180f;
            case COUNTERCLOCKWISE_90 -> -90f;
        };
        for (int i = 0; i < a.size(); i++) {
            MacroAction act = a.get(i);
            BlockPos r = relOf(act);
            if (r != null) act = withRel(act, r.rotate(rot));
            act = withFace(act, rot::rotate);
            act = withYaw(act, y -> y + off);
            a.set(i, act);
        }
        return withActions(p, seg, a);
    }

    /** `to` with the turn (props) of `old`, so "replace oak_stairs spruce_stairs" keeps which way they face. */
    static String keepProps(String old, String to) {
        if (to.contains("[")) return to;
        return BlockIds.withProps(to, BlockIds.props(old));
    }

    /** Replaces a block/item id everywhere (seg = -1 for every segment). Ids without ':' get "minecraft:". */
    public static MacroProgram replaceId(MacroProgram p, int seg, String from, String to) {
        String f = id(from), t = id(to);
        List<Segment> segs = new ArrayList<>(p.segments());
        for (int s = 0; s < segs.size(); s++) {
            if (seg >= 0 && s != seg) continue;
            Segment old = segs.get(s);
            List<MacroAction> a = new ArrayList<>(old.actions());
            for (int i = 0; i < a.size(); i++) {
                a.set(i, switch (a.get(i)) {
                    case MacroAction.PlaceBlock b when f.equals(BlockIds.baseId(b.blockId())) ->
                            new MacroAction.PlaceBlock(b.tick(), b.rel(), keepProps(b.blockId(), t), b.face());
                    case MacroAction.BreakBlock b when f.equals(BlockIds.baseId(b.blockId())) ->
                            new MacroAction.BreakBlock(b.tick(), b.rel(), keepProps(b.blockId(), t));
                    case MacroAction.UseOnBlock u when f.equals(u.itemId()) -> new MacroAction.UseOnBlock(u.tick(), u.rel(), u.face(), t);
                    case MacroAction.UseItem u when f.equals(u.itemId()) -> new MacroAction.UseItem(u.tick(), t);
                    case MacroAction.GuiClick g when f.equals(g.expectedItemId()) -> new MacroAction.GuiClick(g.tick(), g.title(), g.slot(), g.button(), g.clickType(), t);
                    default -> a.get(i);
                });
            }
            segs.set(s, new Segment(old.index(), old.recordedOrigin(), old.dimension(), a));
        }
        return build(p, segs, placements(p));
    }

    public static String id(String s) {
        s = s.trim();
        return s.isEmpty() || s.equals("*") || s.contains(":") ? s : "minecraft:" + s;
    }

    /** Cuts `start` frames from the beginning and `end` frames from the end of a RawInput. */
    public static MacroProgram trimRaw(MacroProgram p, int seg, int idx, int start, int end) {
        checkRange(p, seg, idx, idx);
        if (!(p.segments().get(seg).actions().get(idx) instanceof MacroAction.RawInput r)) {
            throw new IllegalArgumentException("Action " + (idx + 1) + " is not raw input");
        }
        int n = r.frames().size();
        if (start < 0 || end < 0 || start + end >= n) throw new IllegalArgumentException("Raw input has only " + n + " frames");
        return replace(p, seg, idx, new MacroAction.RawInput(r.tick(), List.copyOf(r.frames().subList(start, n - end))));
    }

    /**
     * A wait, using the project's wait convention: RawInput frames with zero-length down[]/clicks[]
     * (one frame = one tick; the executor leaves the camera alone for them). yaw/pitch are still
     * filled from the last raw frame before it (or the fallback) in case an older executor applies them.
     */
    public static MacroAction waitAction(MacroProgram p, int seg, int at, int ticks, float yaw, float pitch) {
        if (ticks < 1 || ticks > 20 * 60 * 10) throw new IllegalArgumentException("Wait must be 1-12000 ticks");
        List<MacroAction> a = p.segments().get(seg).actions();
        for (int i = Math.min(at, a.size()) - 1; i >= 0; i--) {
            if (a.get(i) instanceof MacroAction.RawInput r && r.frames() != null && !r.frames().isEmpty()) {
                Frame last = r.frames().get(r.frames().size() - 1);
                yaw = last.yaw();
                pitch = last.pitch();
                break;
            }
        }
        int tick = at > 0 && at <= a.size() ? a.get(at - 1).tick() : 0;
        List<Frame> frames = new ArrayList<>(ticks);
        for (int i = 0; i < ticks; i++) frames.add(new Frame(yaw, pitch, -1, new boolean[0], new int[0]));
        return new MacroAction.RawInput(tick, frames);
    }

    /** Removes all raw input actions (seg = -1: everywhere). */
    public static MacroProgram stripRaw(MacroProgram p, int seg) {
        List<Segment> segs = new ArrayList<>(p.segments());
        for (int s = 0; s < segs.size(); s++) {
            if (seg >= 0 && s != seg) continue;
            Segment old = segs.get(s);
            List<MacroAction> a = new ArrayList<>(old.actions());
            a.removeIf(x -> x instanceof MacroAction.RawInput);
            segs.set(s, new Segment(old.index(), old.recordedOrigin(), old.dimension(), a));
        }
        return build(p, segs, placements(p));
    }

    /** Tidies a segment: drops repeated MoveTo to the same spot and empty raw input. */
    public static MacroProgram cleanup(MacroProgram p, int seg) {
        List<MacroAction> a = actions(p, seg);
        List<MacroAction> out = new ArrayList<>();
        for (MacroAction act : a) {
            if (act instanceof MacroAction.RawInput r && (r.frames() == null || r.frames().isEmpty())) continue;
            if (act instanceof MacroAction.MoveTo m && !out.isEmpty()
                    && out.get(out.size() - 1) instanceof MacroAction.MoveTo prev && prev.rel().equals(m.rel())) continue;
            out.add(act);
        }
        return withActions(p, seg, out);
    }

    /**
     * Adds a new segment after `seg` that tears down what `seg` built: every placed block is broken,
     * last placed first, walking to where the player stood when placing it.
     */
    public static MacroProgram tearDown(MacroProgram p, int seg) {
        Segment s = p.segments().get(seg);
        List<MacroAction> out = new ArrayList<>();
        BlockPos stand = BlockPos.ZERO;
        List<MacroAction[]> pairs = new ArrayList<>();
        for (MacroAction a : s.actions()) {
            if (a instanceof MacroAction.MoveTo m) stand = m.rel();
            if (a instanceof MacroAction.PlaceBlock b) {
                pairs.add(new MacroAction[]{new MacroAction.MoveTo(b.tick(), stand), new MacroAction.BreakBlock(b.tick(), b.rel(), b.blockId())});
            }
        }
        if (pairs.isEmpty()) throw new IllegalArgumentException("Segment " + (seg + 1) + " places no blocks");
        Collections.reverse(pairs);
        BlockPos lastStand = null;
        for (MacroAction[] pr : pairs) {
            BlockPos at = ((MacroAction.MoveTo) pr[0]).rel();
            if (!at.equals(lastStand)) out.add(pr[0]);
            lastStand = at;
            out.add(pr[1]);
        }
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        segs.add(seg + 1, new Segment(0, s.recordedOrigin(), s.dimension(), out));
        pls.add(seg + 1, pls.get(seg));
        return build(p, segs, pls);
    }

    // ------------------------------------------------------------------ segments

    /**
     * Splits so that action `at` starts a new segment. The new segment's origin is where the player
     * stood (last MoveTo before `at`), and its placement keeps everything exactly where it was.
     */
    public static MacroProgram split(MacroProgram p, int seg, int at) {
        Segment s = p.segments().get(seg);
        List<MacroAction> a = s.actions();
        if (at <= 0 || at >= a.size()) throw new IllegalArgumentException("Pick an action in the middle to split at");
        BlockPos pivot = BlockPos.ZERO;
        for (int i = 0; i < at; i++) if (a.get(i) instanceof MacroAction.MoveTo m) pivot = m.rel();
        List<MacroAction> tail = new ArrayList<>();
        for (MacroAction act : a.subList(at, a.size())) {
            BlockPos r = relOf(act);
            tail.add(r == null ? act : withRel(act, r.subtract(pivot)));
        }
        Placement pl = placementFor(p, seg);
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        segs.set(seg, new Segment(0, s.recordedOrigin(), s.dimension(), new ArrayList<>(a.subList(0, at))));
        segs.add(seg + 1, new Segment(0, s.recordedOrigin().offset(pivot), s.dimension(), tail));
        pls.add(seg + 1, new Placement(pl.toWorld(pivot), pl.rotation()));
        return build(p, segs, pls);
    }

    /** Joins segment `seg` with the next one (same dimension); the joined part follows seg's placement. */
    public static MacroProgram merge(MacroProgram p, int seg) {
        if (seg < 0 || seg + 1 >= p.segments().size()) throw new IllegalArgumentException("No next segment to merge with");
        Segment s = p.segments().get(seg), n = p.segments().get(seg + 1);
        if (s.dimension() != null && n.dimension() != null && !s.dimension().equals(n.dimension())) {
            throw new IllegalArgumentException("Segments are in different dimensions");
        }
        BlockPos delta = n.recordedOrigin().subtract(s.recordedOrigin());
        List<MacroAction> a = new ArrayList<>(s.actions());
        for (MacroAction act : n.actions()) {
            BlockPos r = relOf(act);
            a.add(r == null ? act : withRel(act, r.offset(delta)));
        }
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        segs.set(seg, new Segment(0, s.recordedOrigin(), s.dimension(), a));
        segs.remove(seg + 1);
        pls.remove(seg + 1);
        return build(p, segs, pls);
    }

    public static MacroProgram deleteSegment(MacroProgram p, int seg) {
        if (p.segments().size() <= 1) throw new IllegalArgumentException("Can't delete the only segment");
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        segs.remove(seg);
        pls.remove(seg);
        return build(p, segs, pls);
    }

    public static MacroProgram duplicateSegment(MacroProgram p, int seg) {
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        segs.add(seg + 1, segs.get(seg));
        pls.add(seg + 1, pls.get(seg));
        return build(p, segs, pls);
    }

    public static MacroProgram moveSegment(MacroProgram p, int seg, int delta) {
        int to = seg + delta;
        if (to < 0 || to >= p.segments().size()) return p;
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        Collections.swap(segs, seg, to);
        Collections.swap(pls, seg, to);
        return build(p, segs, pls);
    }

    /** Inserts every segment of `other` (with its placements) after segment `after` (-1 = at the start). */
    public static MacroProgram splice(MacroProgram p, MacroProgram other, int after) {
        if (other.segments() == null || other.segments().isEmpty()) throw new IllegalArgumentException("\"" + other.name() + "\" has no segments");
        List<Segment> segs = new ArrayList<>(p.segments());
        List<Placement> pls = placements(p);
        int at = Math.max(0, Math.min(segs.size(), after + 1));
        segs.addAll(at, other.segments());
        pls.addAll(at, placements(other));
        return build(p, segs, pls);
    }

    // ------------------------------------------------------------------ program

    public static MacroProgram renamed(MacroProgram p, String name) {
        return new MacroProgram(name, p.raw(), p.segments(), placements(p), p.repetitions());
    }

    public static MacroProgram withRepetitions(MacroProgram p, int reps) {
        if (reps < 1 || reps > 10_000) throw new IllegalArgumentException("Repetitions must be 1-10000");
        return new MacroProgram(p.name(), p.raw(), p.segments(), placements(p), reps);
    }

    /** Block id -> count placed (whole program, once; multiply by repetitions yourself). */
    public static Map<String, Integer> materials(MacroProgram p) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Segment s : p.segments()) {
            for (MacroAction a : s.actions()) {
                if (a instanceof MacroAction.PlaceBlock b) m.merge(BlockIds.baseId(b.blockId()), 1, Integer::sum);
            }
        }
        return m;
    }
}
