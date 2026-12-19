package dev.buildingmod.macro.check;

import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.v4.AreaMath;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongFunction;

/**
 * X3 pure logic (no Minecraft classes, unit-tested): compares what the build wants with what the world
 * has, and orders the fixes.
 *
 * A block counts as right when its base id is the same (or a known "the game changes it by itself" pair,
 * like grass turning into dirt under a block) and the props that decide how it is turned match:
 * facing, axis, half, and type for slabs (top/bottom/double). Other props (waterlogged, lit, power,
 * chest left/right...) are free, the game sets them itself.
 */
public final class CheckLogic {
    private CheckLogic() {}

    /** Props that decide how a block is turned. "type" only counts for slabs (see {@link #propsMatch}). */
    static final List<String> TURN_PROPS = List.of("facing", "axis", "half", "type");
    private static final Set<String> SLAB_TYPES = Set.of("top", "bottom", "double");

    /** Pairs where the game swaps the block by itself; the first one wanted, the second one found = right. */
    private static final Map<String, Set<String>> SAME_ENOUGH = Map.of(
            "minecraft:grass_block", Set.of("minecraft:dirt"),
            "minecraft:dirt_path", Set.of("minecraft:dirt"),
            "minecraft:farmland", Set.of("minecraft:dirt"),
            "minecraft:mycelium", Set.of("minecraft:dirt"),
            "minecraft:podzol", Set.of("minecraft:dirt"));

    /**
     * One block to fix. wanted = id with props. turned = the right block is there but turned the wrong
     * way (it has to be broken first, placing again would do nothing). found = what is there now.
     */
    public record Wrong(long key, String wanted, String found, boolean turned) {}

    /** checked = blocks compared (loaded ones), notLoaded = skipped because their chunk is not loaded. */
    public record Outcome(int checked, int notLoaded, List<Wrong> wrong) {}

    /**
     * @param wanted AreaMath.key -> wanted block id with props (BuildRun.wanted)
     * @param world  AreaMath.key -> block id with props in the world now, null = chunk not loaded
     */
    public static Outcome compare(Map<Long, String> wanted, LongFunction<String> world) {
        int checked = 0, notLoaded = 0;
        List<Wrong> wrong = new ArrayList<>();
        for (Map.Entry<Long, String> e : wanted.entrySet()) {
            long k = e.getKey();
            String want = e.getValue();
            String have = world.apply(k);
            if (have == null) {
                notLoaded++;
                continue;
            }
            checked++;
            String wb = BlockIds.baseId(want), hb = BlockIds.baseId(have);
            if (!sameBlock(wb, hb)) {
                wrong.add(new Wrong(k, want, have, false));
            } else if (wb.equals(hb) && !propsMatch(BlockIds.props(want), BlockIds.props(have))) {
                wrong.add(new Wrong(k, want, have, true));
            }
        }
        wrong.sort(ORDER);
        return new Outcome(checked, notLoaded, List.copyOf(wrong));
    }

    static boolean sameBlock(String wantedBase, String foundBase) {
        if (wantedBase.equals(foundBase)) return true;
        Set<String> ok = SAME_ENOUGH.get(wantedBase);
        return ok != null && ok.contains(foundBase);
    }

    /** facing/axis/half and slab type equal where both sides name them. */
    static boolean propsMatch(Map<String, String> want, Map<String, String> have) {
        for (String k : TURN_PROPS) {
            String w = want.get(k), h = have.get(k);
            if (w == null || h == null) continue;
            if (k.equals("type") && !SLAB_TYPES.contains(w)) continue; // chests: single/left/right is automatic
            if (!w.equals(h)) return false;
        }
        return true;
    }

    /**
     * Bottom layer first (a block may need the one under it to stand on), inside a layer rows by x with z
     * back and forth, so the walk between fixes stays short.
     */
    static final Comparator<Wrong> ORDER = (a, b) -> {
        int ya = AreaMath.y(a.key()), yb = AreaMath.y(b.key());
        if (ya != yb) return Integer.compare(ya, yb);
        int xa = AreaMath.x(a.key()), xb = AreaMath.x(b.key());
        if (xa != xb) return Integer.compare(xa, xb);
        int dir = Math.floorMod(xa, 2) == 0 ? 1 : -1;
        return dir * Integer.compare(AreaMath.z(a.key()), AreaMath.z(b.key()));
    };

    /** "x y z" of a key, for chat messages. */
    public static String pos(long key) {
        return AreaMath.x(key) + " " + AreaMath.y(key) + " " + AreaMath.z(key);
    }

    /** Short name for messages: "minecraft:oak_stairs[facing=east]" -> "oak stairs". */
    public static String nice(String id) {
        String b = BlockIds.baseId(id == null ? "" : id);
        int c = b.indexOf(':');
        return (c >= 0 ? b.substring(c + 1) : b).replace('_', ' ');
    }
}
