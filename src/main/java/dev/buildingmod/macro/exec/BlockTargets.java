package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.extract.EventTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure logic (unit-tested): for every recording tick on which the crosshair had to be on a certain block,
 * which block and face that was. Timeline replay uses it to keep each click on the recorded block
 * ({@code playback/BlockAimHook}).
 * <ul>
 *   <li>PLACE at tick t: the click on tick t hit the block the new one was placed against
 *       ({@code pos - face}), on {@code face}.</li>
 *   <li>USE_BLOCK at tick t: the clicked block and face (doors, buttons, chests...).</li>
 *   <li>BREAK at tick t: mining is the attack key held over several ticks before the block went;
 *       every tick back from t while attack was held (and after the previous break) aims at it, any face.</li>
 * </ul>
 * A click beats a break when both fall on one tick. Positions are the recorded (absolute) ones.
 */
public final class BlockTargets {
    private BlockTargets() {}

    public enum Kind { PLACE, USE, BREAK }

    /** face null = any face of the block. */
    public record Target(BlockPos block, Direction face, Kind kind) {}

    /** Most ticks one break may reach back (a long mine with a slow tool, 30 s). */
    static final int MAX_BREAK_TICKS = 20 * 30;

    public static Map<Integer, Target> of(Recording raw, List<CapturedEvent> events) {
        Map<Integer, Target> out = new HashMap<>();
        if (raw == null || events == null || events.isEmpty()) return out;
        List<CapturedEvent> ev = new ArrayList<>(events);
        ev.sort(Comparator.comparingInt(CapturedEvent::tick));
        for (CapturedEvent e : ev) {
            if (e.pos() == null || e.face() == null) continue;
            if (EventTypes.PLACE.equals(e.type())) {
                out.put(e.tick(), new Target(e.pos().relative(e.face().getOpposite()).immutable(), e.face(), Kind.PLACE));
            } else if (EventTypes.USE_BLOCK.equals(e.type())) {
                out.put(e.tick(), new Target(e.pos().immutable(), e.face(), Kind.USE));
            }
        }
        int attack = raw.keyIds().indexOf("key.attack");
        List<Frame> frames = raw.frames();
        int lastBreak = -1;
        for (CapturedEvent e : ev) {
            if (!EventTypes.BREAK.equals(e.type()) || e.pos() == null) continue;
            Target t = new Target(e.pos().immutable(), null, Kind.BREAK);
            int stop = Math.max(lastBreak, e.tick() - MAX_BREAK_TICKS);
            for (int k = e.tick(); k > stop; k--) {
                if (k != e.tick() && !attackHeld(frames, k, attack)) break;
                out.putIfAbsent(k, t);
            }
            lastBreak = e.tick();
        }
        return out;
    }

    static boolean attackHeld(List<Frame> frames, int tick, int attack) {
        if (attack < 0 || tick < 0 || tick >= frames.size()) return false;
        Frame f = frames.get(tick);
        return (attack < f.down().length && f.down()[attack]) || (attack < f.clicks().length && f.clicks()[attack] > 0);
    }
}
