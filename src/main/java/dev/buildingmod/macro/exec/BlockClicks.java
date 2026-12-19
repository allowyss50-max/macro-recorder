package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.action.MacroAction;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Timing of the executor's own block clicks (semantic mode: schematics, co-op, "build elsewhere"), so
 * placing and breaking look and feel like the player doing it:
 * <ul>
 *   <li>{@link #sameFacing}: a block is placed in the tick it is aimed at; only a block whose facing
 *       depends on where the player looks, and only when the turn changes that facing, waits one tick so
 *       the server has the new rotation first.</li>
 *   <li>{@link Clock}: a recorded place/break/use never runs earlier than it did in the recording
 *       (counted from the first one of the repetition), so the rhythm of the recording is kept; when the
 *       run is late (walking, refilling) it goes at once and the rest keeps the recorded spacing.</li>
 *   <li>{@link AreaWait}: after a drill broke a whole cube, the other blocks of that cube are about to
 *       disappear on the client too; a break step there waits a moment for that instead of drilling again.</li>
 * </ul>
 * Pure logic except {@link #heldAreaSize} (unit-tested in BlockClicksTest).
 */
public final class BlockClicks {
    private BlockClicks() {}

    /** Ticks a run waits at its very end after a click that finished on the client's prediction. */
    public static final int SETTLE_TICKS = 3;

    /** Degrees a rotation must stay away from a facing boundary to be sure the server agrees. */
    static final float MARGIN = 5f;

    /**
     * True when a block placed with rotation (yaw1, pitch1) faces the same way as with (yaw0, pitch0),
     * the rotation the server has now: same horizontal quarter (not near its edge) and the same
     * "looking up/down" (|pitch| over 45) state.
     */
    public static boolean sameFacing(float yaw0, float pitch0, float yaw1, float pitch1) {
        int q0 = quarter(yaw0), q1 = quarter(yaw1);
        if (q0 < 0 || q1 < 0 || q0 != q1) return false;
        int v0 = vertical(pitch0), v1 = vertical(pitch1);
        return v0 != Integer.MIN_VALUE && v0 == v1;
    }

    /** 0 south, 1 west, 2 north, 3 east; -1 within MARGIN of a boundary. */
    static int quarter(float yaw) {
        float y = ((yaw % 360f) + 360f) % 360f; // 0..360, 0 = south
        float shifted = (y + 45f) % 360f;       // quarter boundaries at multiples of 90
        float into = shifted % 90f;
        if (into < MARGIN || into > 90f - MARGIN) return -1;
        return (int) (shifted / 90f);
    }

    /** 1 looking down, -1 up, 0 level; MIN_VALUE near the 45 degree boundary. */
    static int vertical(float pitch) {
        float a = Math.abs(pitch);
        if (Math.abs(a - 45f) < MARGIN) return Integer.MIN_VALUE;
        return a < 45f ? 0 : pitch > 0 ? 1 : -1;
    }

    /** Actions whose moment in the recording matters (the rest only lead up to them). */
    public static boolean timed(MacroAction a) {
        return a instanceof MacroAction.PlaceBlock || a instanceof MacroAction.BreakBlock
                || a instanceof MacroAction.UseOnBlock;
    }

    /** Never-early clock for recorded actions; reset at every repetition. */
    public static final class Clock {
        private boolean started;
        private long offset;

        public void reset() {
            started = false;
        }

        /** True = too early, wait. now = running ticks of the run; tick = recorded tick of the action. */
        public boolean early(long now, int tick) {
            if (tick < 0) return false;
            if (!started) {
                started = true;
                offset = now - tick;
                return false;
            }
            if (now < tick + offset) return true;
            offset = Math.max(offset, now - tick); // late: keep the recorded spacing from here on
            return false;
        }
    }

    /** Blocks a drill just broke on the server, waited for on the client. */
    public static final class AreaWait {
        /** Ticks to wait for the server's block updates (a slow server takes a few). */
        static final int WAIT = 10;
        private final Map<BlockPos, Long> until = new HashMap<>();

        public void clear() {
            until.clear();
        }

        /** A drill of size (3 or 5) broke the block at centre at tick now. */
        public void broke(BlockPos centre, int size, long now) {
            int r = size / 2;
            if (r <= 0) return;
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        until.put(centre.offset(dx, dy, dz), now + WAIT);
                    }
                }
            }
        }

        /** True while pos is expected to vanish by itself. */
        public boolean waiting(BlockPos pos, long now) {
            for (Iterator<Map.Entry<BlockPos, Long>> it = until.entrySet().iterator(); it.hasNext(); ) {
                if (it.next().getValue() < now) it.remove();
            }
            Long u = until.get(pos);
            return u != null && now <= u;
        }

        /** The block is gone (or was mined after all): stop waiting for it. */
        public void done(BlockPos pos) {
            until.remove(pos);
        }
    }

    /** Area size of the special tool in the main hand (1 = normal tool or none). */
    public static int heldAreaSize(Minecraft mc) {
        if (mc.player == null) return 1;
        try {
            dev.buildingmod.macro.drill.SpecialTool t = dev.buildingmod.macro.drill.SpecialTools.of(mc.player.getMainHandItem());
            return t == null ? 1 : t.size();
        } catch (RuntimeException | LinkageError e) {
            return 1;
        }
    }
}
