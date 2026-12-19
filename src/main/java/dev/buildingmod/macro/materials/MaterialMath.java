package dev.buildingmod.macro.materials;

import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Pure logic of the material list.
 * - PlaceBlock: one item per placement, at the WORLD position (placement applied). A spot that already
 *   holds that block is skipped, unless the program also breaks that spot (a farm-like loop): then every
 *   placement there counts, times repetitions.
 * - UseItem with an item: consumed every repetition (food, pearls…).
 */
public final class MaterialMath {
    private MaterialMath() {}

    /** Is blockId already at pos in dimension? Unknown (unloaded, other dimension) = false. */
    public interface World {
        boolean isPlaced(String dimension, BlockPos pos, String blockId);
    }

    public record Row(String itemId, int needed, int inInventory, int inChests) {
        public int collected() {
            return Math.min(needed, inInventory + inChests);
        }

        public int missing() {
            return Math.max(0, needed - inInventory - inChests);
        }
    }

    public static Placement placementFor(MacroProgram p, int segIndex) {
        Segment s = p.segments().get(segIndex);
        if (p.placements() != null && segIndex < p.placements().size() && p.placements().get(segIndex) != null) {
            return p.placements().get(segIndex);
        }
        return new Placement(s.recordedOrigin(), Rotation.NONE);
    }

    public static Map<String, Integer> required(MacroProgram p, World world, Function<String, String> blockToItem) {
        Map<String, Integer> out = new TreeMap<>();
        if (p == null || p.segments() == null) return out;
        int reps = Math.max(1, p.repetitions());

        Set<String> broken = new HashSet<>();
        for (int i = 0; i < p.segments().size(); i++) {
            Segment s = p.segments().get(i);
            Placement pl = placementFor(p, i);
            for (MacroAction a : s.actions()) {
                if (a instanceof MacroAction.BreakBlock b) broken.add(key(s.dimension(), pl.toWorld(b.rel())));
            }
        }

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < p.segments().size(); i++) {
            Segment s = p.segments().get(i);
            Placement pl = placementFor(p, i);
            for (MacroAction a : s.actions()) {
                if (a instanceof MacroAction.PlaceBlock pb) {
                    // blockId may carry state props ("oak_stairs[facing=north]"): count and compare the base block.
                    String base = BlockIds.baseId(pb.blockId());
                    String item = blockToItem.apply(base);
                    if (item == null || item.isEmpty() || item.equals("minecraft:air")) continue;
                    BlockPos wp = pl.toWorld(pb.rel());
                    String k = key(s.dimension(), wp);
                    if (broken.contains(k)) {
                        out.merge(item, reps, Integer::sum);
                    } else if (seen.add(k) && !world.isPlaced(s.dimension(), wp, base)) {
                        out.merge(item, 1, Integer::sum);
                    }
                } else if (a instanceof MacroAction.UseItem u && u.itemId() != null && !u.itemId().isEmpty()) {
                    out.merge(u.itemId(), reps, Integer::sum);
                }
            }
        }
        return out;
    }

    /** Rows for every needed item: most missing first, then by name. */
    public static List<Row> rows(Map<String, Integer> required, Map<String, Integer> inventory,
                                 Map<String, Integer> chests) {
        List<Row> rows = new ArrayList<>();
        required.forEach((id, n) -> {
            if (n > 0) rows.add(new Row(id, n, inventory.getOrDefault(id, 0), chests.getOrDefault(id, 0)));
        });
        rows.sort(Comparator.comparingInt(Row::missing).reversed().thenComparing(Row::itemId));
        return rows;
    }

    public static int totalMissing(List<Row> rows) {
        int n = 0;
        for (Row r : rows) n += r.missing();
        return n;
    }

    static String key(String dimension, BlockPos p) {
        return dimension + "|" + p.getX() + "|" + p.getY() + "|" + p.getZ();
    }
}
