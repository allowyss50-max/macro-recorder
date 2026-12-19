package dev.buildingmod.macro.extract;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.modules.ActionExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.Comparator;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * Turns a raw recording plus the world events seen while recording into segments of relative actions.
 * Pure logic: no game state is read, so it is unit-tested without Minecraft running.
 *
 * <ul>
 *   <li>A new segment starts at every TELEPORT event; its origin is the feet block after the jump.
 *       Segment 0 starts at the recording's start position.</li>
 *   <li>POSITION samples become MoveTo waypoints (only when the feet block changed).</li>
 *   <li>Every Command is preceded by a MoveTo to the last known feet position (the preview puts the
 *       command marker there).</li>
 *   <li>A COMMAND teleports if a TELEPORT follows within {@link #TELEPORT_WINDOW_TICKS} ticks,
 *       before any other command.</li>
 *   <li>Ticks where the drop or swap-hands key was pressed become RawInput (consecutive ticks merged),
 *       because no world event describes them.</li>
 * </ul>
 */
public final class DefaultActionExtractor implements ActionExtractor {
    public static final int TELEPORT_WINDOW_TICKS = 60;
    /** Keys whose presses have no world event, so they are replayed as raw input. */
    static final List<String> RAW_KEYS = List.of("key.drop", "key.swapOffhand");

    private final EventSource events;
    private final Consumer<String> warn;

    /** @param events where finished recordings' events come from; @param warn gets non-fatal problems */
    public DefaultActionExtractor(EventSource events, Consumer<String> warn) {
        this.events = events;
        this.warn = warn;
    }

    /** Extractor without stored events (programFor then gives raw-only segments). */
    public DefaultActionExtractor() {
        this(raw -> List.of(), msg -> {});
    }

    @Override
    public MacroProgram programFor(Recording raw) {
        List<CapturedEvent> ev;
        try {
            ev = events.eventsFor(raw);
        } catch (IOException | RuntimeException e) {
            warn.accept("could not read events of " + raw.name() + ": " + e.getMessage());
            ev = List.of();
        }
        List<Segment> segments = extract(raw, ev);
        List<Placement> placements = new ArrayList<>(segments.size());
        for (Segment s : segments) placements.add(new Placement(s.recordedOrigin(), Rotation.NONE));
        return new MacroProgram(raw.name(), raw, segments, List.copyOf(placements), Math.max(1, Settings.repetitions));
    }

    @Override
    public List<Segment> extract(Recording raw, List<CapturedEvent> events) {
        List<CapturedEvent> ev = new ArrayList<>(events);
        ev.sort(Comparator.comparingInt(CapturedEvent::tick)); // stable: keeps capture order within a tick

        List<Item> items = new ArrayList<>();
        for (int i = 0; i < ev.size(); i++) items.add(new Item(ev.get(i).tick(), 0, i, null));
        for (MacroAction.RawInput r : rawInputs(raw)) items.add(new Item(r.tick(), 1, 0, r));
        items.sort(Comparator.comparingInt(Item::tick).thenComparingInt(Item::kind).thenComparingInt(Item::index));

        List<Segment> segments = new ArrayList<>();
        BlockPos origin = BlockPos.containing(raw.startX(), raw.startY(), raw.startZ());
        String dim = firstDimension(ev);
        List<MacroAction> actions = new ArrayList<>();
        BlockPos lastMove = new BlockPos(0, 0, 0);
        BlockPos lastFeet = origin;

        for (Item it : items) {
            if (it.raw != null) {
                actions.add(it.raw);
                continue;
            }
            CapturedEvent e = ev.get(it.index);
            switch (e.type()) {
                case EventTypes.TELEPORT -> {
                    segments.add(new Segment(segments.size(), origin, dim, List.copyOf(actions)));
                    actions = new ArrayList<>();
                    if (e.pos() != null) origin = e.pos();
                    lastFeet = origin;
                    if (e.text() != null && !e.text().isBlank()) dim = e.text();
                    lastMove = new BlockPos(0, 0, 0);
                }
                case EventTypes.POSITION -> {
                    if (e.pos() == null) continue;
                    lastFeet = e.pos();
                    BlockPos rel = rel(e.pos(), origin);
                    if (!rel.equals(lastMove)) {
                        actions.add(new MacroAction.MoveTo(e.tick(), rel));
                        lastMove = rel;
                    }
                }
                case EventTypes.PLACE -> {
                    if (e.pos() != null) actions.add(new MacroAction.PlaceBlock(e.tick(), rel(e.pos(), origin), placedId(e), e.face()));
                }
                case EventTypes.BREAK -> {
                    if (e.pos() != null) actions.add(new MacroAction.BreakBlock(e.tick(), rel(e.pos(), origin),
                            e.id() == null || e.id().isEmpty() ? "*" : e.id()));
                }
                case EventTypes.USE_BLOCK -> {
                    if (e.pos() != null) actions.add(new MacroAction.UseOnBlock(e.tick(), rel(e.pos(), origin), e.face(), nz(e.id())));
                }
                case EventTypes.USE_ITEM -> actions.add(new MacroAction.UseItem(e.tick(), nz(e.id())));
                case EventTypes.COMMAND -> {
                    String cmd = nz(e.text()).strip();
                    if (cmd.startsWith("/")) cmd = cmd.substring(1);
                    lastMove = rel(lastFeet, origin);
                    actions.add(new MacroAction.MoveTo(e.tick(), lastMove));
                    actions.add(new MacroAction.Command(e.tick(), cmd, teleportFollows(ev, it.index)));
                }
                case EventTypes.GUI_CLICK -> actions.add(new MacroAction.GuiClick(e.tick(),
                        EventTypes.guiTitle(e.text()), e.slot(), e.button(), EventTypes.guiClickType(e.text()), nz(e.id())));
                default -> { /* unknown event type from a newer capture: ignore */ }
            }
        }
        segments.add(new Segment(segments.size(), origin, dim, List.copyOf(actions)));
        return List.copyOf(segments);
    }

    private record Item(int tick, int kind, int index, MacroAction.RawInput raw) {}

    static BlockPos rel(BlockPos abs, BlockPos origin) {
        return new BlockPos(abs.getX() - origin.getX(), abs.getY() - origin.getY(), abs.getZ() - origin.getZ());
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String firstDimension(List<CapturedEvent> ev) {
        for (CapturedEvent e : ev) {
            if (e.type().equals(EventTypes.TELEPORT)) return ""; // dimension before the first jump is unknown
            if (e.type().equals(EventTypes.POSITION) && e.text() != null && !e.text().isBlank()) return e.text();
        }
        return "";
    }

    /** True if a TELEPORT follows the command at index i within the window, before the next command. */
    static boolean teleportFollows(List<CapturedEvent> ev, int i) {
        int t0 = ev.get(i).tick();
        for (int j = i + 1; j < ev.size(); j++) {
            CapturedEvent e = ev.get(j);
            if (e.tick() > t0 + TELEPORT_WINDOW_TICKS) return false;
            if (e.type().equals(EventTypes.COMMAND)) return false;
            if (e.type().equals(EventTypes.TELEPORT)) return true;
        }
        return false;
    }

    /** RawInput for runs of ticks where a key without a world event (drop, swap hands) was pressed. */
    static List<MacroAction.RawInput> rawInputs(Recording raw) {
        List<Integer> idx = new ArrayList<>();
        for (String k : RAW_KEYS) {
            int i = raw.keyIds().indexOf(k);
            if (i >= 0) idx.add(i);
        }
        List<MacroAction.RawInput> out = new ArrayList<>();
        if (idx.isEmpty()) return out;
        int runStart = -1;
        List<Frame> run = new ArrayList<>();
        List<Frame> frames = raw.frames();
        for (int t = 0; t <= frames.size(); t++) {
            boolean hit = false;
            if (t < frames.size()) {
                Frame f = frames.get(t);
                for (int i : idx) if (i < f.clicks().length && f.clicks()[i] > 0) { hit = true; break; }
            }
            if (hit) {
                if (runStart < 0) runStart = t;
                run.add(frames.get(t));
            } else if (runStart >= 0) {
                out.add(new MacroAction.RawInput(runStart, List.copyOf(run)));
                run.clear();
                runStart = -1;
            }
        }
        return out;
    }

    /** Block id of a PLACE event with the recorded turn ("minecraft:oak_stairs[facing=south]"), see BlockIds. */
    static String placedId(CapturedEvent e) {
        String id = nz(e.id());
        String props = e.text();
        if (id.isEmpty() || props == null || !props.startsWith("[") || !props.endsWith("]") || id.contains("[")) return id;
        return id + props;
    }
}
