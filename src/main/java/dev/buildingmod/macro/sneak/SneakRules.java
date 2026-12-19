package dev.buildingmod.macro.sneak;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import net.minecraft.core.BlockPos;

import java.lang.reflect.Method;
import java.util.function.Predicate;

/**
 * Pure sneak rules (unit-tested): when playback must hold shift and where a sneaking player really stands.
 * Owner: "sneak/shift" thread (HANDOFF T9).
 */
public final class SneakRules {
    /** KeyMapping name of the sneak key, as stored in {@link Recording#keyIds()}. */
    public static final String SNEAK_KEY = "key.sneak";

    private SneakRules() {}

    /** True when the recording had shift held at {@code tick} (false when unknown: no frames, wait tick, out of range). */
    public static boolean sneakingAt(Recording raw, int tick) {
        if (raw == null || raw.keyIds() == null || raw.frames() == null) return false;
        if (tick < 0 || tick >= raw.frames().size()) return false;
        int i = raw.keyIds().indexOf(SNEAK_KEY);
        if (i < 0) return false;
        Frame f = raw.frames().get(tick);
        return f != null && i < f.down().length && f.down()[i];
    }

    /**
     * Right-clicking a block of this class does something by itself (chest opens, door swings, crafting
     * table opens, button presses…), so a block can only be placed against it while sneaking. Detected by
     * whether the block class (below Block) overrides the vanilla use methods. When unsure: true, because
     * sneaking while placing a block is always harmless.
     */
    public static boolean reactsToUse(Class<?> blockClass) {
        return REACTS.get(blockClass);
    }

    /** Names of the vanilla use hooks on BlockBehaviour (checked by SneakRulesTest against the real game). */
    static final String[] USE_METHODS = {"useWithoutItem", "useItemOn"};

    private static final ClassValue<Boolean> REACTS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            try {
                for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                    String n = k.getName();
                    if (n.equals("net.minecraft.world.level.block.Block")
                            || n.equals("net.minecraft.world.level.block.state.BlockBehaviour")) return false;
                    for (Method m : k.getDeclaredMethods()) {
                        for (String use : USE_METHODS) if (m.getName().equals(use)) return true;
                    }
                }
                return true; // not a Block at all: be safe
            } catch (RuntimeException | LinkageError e) {
                return true;
            }
        }
    };

    /**
     * The feet block of a player standing on the ground. Normally the block the feet are in; but a
     * sneaking player can hang over an edge with the centre above air, held up by the block next to it.
     * Then the feet block is over a hole and walking there later falls off: return the block above the
     * one that holds the player instead (same height).
     *
     * @param feet      block containing the player's position (Entity.blockPosition())
     * @param x         player x, @param z player z
     * @param halfWidth half the bounding box width (0.3 for players)
     * @param solid     true for blocks with a collision shape
     */
    public static BlockPos standingFeet(BlockPos feet, double x, double z, double halfWidth, Predicate<BlockPos> solid) {
        if (solid.test(feet)) return feet; // standing on a slab, carpet, snow… inside the feet block
        BlockPos below = feet.below();
        if (solid.test(below)) return feet;
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos n = below.offset(dx, 0, dz);
                // The block's column must be under the player's box.
                if (x + halfWidth <= n.getX() || x - halfWidth >= n.getX() + 1) continue;
                if (z + halfWidth <= n.getZ() || z - halfWidth >= n.getZ() + 1) continue;
                if (!solid.test(n)) continue;
                double cx = n.getX() + 0.5 - x, cz = n.getZ() + 0.5 - z;
                double d = cx * cx + cz * cz;
                if (d < bestD) {
                    bestD = d;
                    best = n;
                }
            }
        }
        return best == null ? feet : best.above();
    }
}
