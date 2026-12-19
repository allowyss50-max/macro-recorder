package dev.buildingmod.macro.schematic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides the order and the clicked face for every block of a region. Pure logic (no Minecraft classes).
 *
 * <ul>
 *   <li>Layer by layer, bottom-up.</li>
 *   <li>In a layer, solid blocks first: those standing on a placed block (or on the ground layer) in a
 *       serpentine walk, then blocks that hang off an already placed neighbour (overhangs, bridges).</li>
 *   <li>Gravity blocks (sand, gravel, concrete powder, anvils...) only once the block below is placed.</li>
 *   <li>Then attached blocks of that layer (torches, ladders, buttons, signs, carpets, rails, plants...),
 *       after the block they hang on.</li>
 *   <li>Skipped: liquids, fire, portals, piston heads, upper halves of doors/tall plants, bed heads.</li>
 * </ul>
 * Face = the face of the neighbour that is clicked (same meaning as {@code PlaceBlock.face}), as a
 * Direction name: UP = click the top of the block below.
 */
public final class BuildOrder {
    public record Step(int x, int y, int z, String blockId, String face, Map<String, String> properties) {}

    public record Result(List<Step> steps, List<String> warnings) {}

    private BuildOrder() {}

    static final Set<String> SKIP = Set.of(
            "minecraft:water", "minecraft:lava", "minecraft:bubble_column", "minecraft:fire", "minecraft:soul_fire",
            "minecraft:nether_portal", "minecraft:end_portal", "minecraft:end_gateway", "minecraft:piston_head",
            "minecraft:moving_piston", "minecraft:structure_void", "minecraft:light", "minecraft:barrier");

    static final Set<String> GRAVITY = Set.of(
            "minecraft:sand", "minecraft:red_sand", "minecraft:gravel", "minecraft:suspicious_sand",
            "minecraft:suspicious_gravel", "minecraft:anvil", "minecraft:chipped_anvil", "minecraft:damaged_anvil",
            "minecraft:dragon_egg", "minecraft:scaffolding", "minecraft:pointed_dripstone");

    public static boolean isGravity(String id) {
        return GRAVITY.contains(id) || id.endsWith("_concrete_powder");
    }

    static boolean skip(Schematic.Block b) {
        if (SKIP.contains(b.id())) return true;
        if (b.prop("half").equals("upper")) return true;     // doors, tall flowers: lower half places both
        if (b.prop("part").equals("head") && b.id().endsWith("_bed")) return true;
        return false;
    }

    private static final String[] ATTACHED_PARTS = {
            "torch", "ladder", "button", "lever", "_sign", "banner", "carpet", "rail", "redstone_wire", "repeater",
            "comparator", "pressure_plate", "sapling", "flower", "tulip", "dandelion", "poppy", "orchid", "allium",
            "azure_bluet", "oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose", "mushroom", "fern",
            "short_grass", "tall_grass", "dead_bush", "vine", "lantern", "candle", "_door", "_bed", "tripwire",
            "lily_pad", "sugar_cane", "cactus", "bamboo", "kelp", "seagrass", "coral", "cocoa", "chain", "_head",
            "_skull", "item_frame", "snow", "wheat", "carrots", "potatoes", "beetroots", "sweet_berry_bush",
            "nether_wart", "amethyst_cluster", "_bud", "glow_lichen", "sculk_vein", "moss_carpet", "pink_petals",
            "spore_blossom", "hanging_roots", "dripleaf", "frogspawn", "turtle_egg", "sea_pickle", "lichen"};

    /** Blocks that hang on or stand on another block and cannot be the support of a solid block. */
    static boolean isAttached(Schematic.Block b) {
        if (!b.prop("face").isEmpty() || !b.prop("hanging").isEmpty() || !b.prop("attached").isEmpty()) return true;
        String path = b.id().substring(b.id().indexOf(':') + 1);
        if (path.equals("snow_block") || path.endsWith("_mushroom_block") || path.equals("mushroom_stem")) return false;
        for (String p : ATTACHED_PARTS) if (path.contains(p)) return true;
        return false;
    }

    /** Fixed face from the block state, or null if it depends on which neighbour exists. */
    static String fixedFace(Schematic.Block b) {
        String id = b.id();
        String facing = b.prop("facing").toUpperCase();
        switch (b.prop("face")) { // buttons, levers, grindstones
            case "floor": return "UP";
            case "ceiling": return "DOWN";
            case "wall": return facing.isEmpty() ? null : facing;
            default: break;
        }
        if (b.prop("hanging").equals("true")) return "DOWN";
        if (id.contains("wall_") || id.endsWith(":ladder") || id.endsWith(":tripwire_hook")) {
            return facing.isEmpty() ? null : facing;
        }
        if (id.endsWith(":cocoa") && !facing.isEmpty()) return opposite(facing);
        switch (b.prop("axis")) {
            case "y": return "UP";
            case "x": return "EAST";
            case "z": return "SOUTH";
            default: break;
        }
        if (b.prop("type").equals("top") || b.prop("half").equals("top")) return "DOWN";
        return null;
    }

    static String opposite(String dir) {
        return switch (dir) {
            case "UP" -> "DOWN";
            case "DOWN" -> "UP";
            case "NORTH" -> "SOUTH";
            case "SOUTH" -> "NORTH";
            case "EAST" -> "WEST";
            case "WEST" -> "EAST";
            default -> dir;
        };
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    // neighbour offsets with the face clicked on that neighbour to place at the centre
    private static final int[][] SIDES = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final String[] SIDE_FACE = {"SOUTH", "NORTH", "EAST", "WEST"};

    public static Result plan(Schematic.Region region) {
        List<String> warnings = new ArrayList<>();
        Map<Integer, List<Schematic.Block>> layers = new HashMap<>();
        int skipped = 0;
        for (Schematic.Block b : region.blocks()) {
            if (skip(b)) {
                skipped++;
                continue;
            }
            layers.computeIfAbsent(b.y(), k -> new ArrayList<>()).add(b);
        }
        if (skipped > 0) warnings.add(region.name() + ": skipped " + skipped + " blocks (liquids, fire, portals, upper halves)");

        Set<Long> placed = new HashSet<>();
        List<Step> steps = new ArrayList<>();
        int floating = 0;
        List<Integer> ys = new ArrayList<>(layers.keySet());
        ys.sort(Integer::compare);
        int groundY = ys.isEmpty() ? 0 : ys.get(0);

        for (int y : ys) {
            List<Schematic.Block> solids = new ArrayList<>();
            List<Schematic.Block> attached = new ArrayList<>();
            for (Schematic.Block b : layers.get(y)) (isAttached(b) ? attached : solids).add(b);
            solids.sort(serpentine());
            attached.sort(serpentine());

            Map<Long, Schematic.Block> pending = new HashMap<>();
            for (Schematic.Block b : solids) pending.put(key(b.x(), b.y(), b.z()), b);
            ArrayDeque<Schematic.Block> queue = new ArrayDeque<>();
            List<Schematic.Block> gravityLate = new ArrayList<>();
            // 1) blocks standing on something
            for (Schematic.Block b : solids) {
                if (y == groundY || placed.contains(key(b.x(), y - 1, b.z()))) {
                    pending.remove(key(b.x(), y, b.z()));
                    queue.add(b);
                }
            }
            // 2) grow sideways from placed blocks (overhangs); gravity blocks never hang sideways
            while (true) {
                while (!queue.isEmpty()) {
                    Schematic.Block b = queue.poll();
                    placeSolid(b, y == groundY, placed, steps);
                    for (int[] s : SIDES) {
                        long k = key(b.x() + s[0], y, b.z() + s[2]);
                        Schematic.Block n = pending.get(k);
                        if (n != null && !isGravity(n.id())) {
                            pending.remove(k);
                            queue.add(n);
                        }
                    }
                }
                // gravity blocks waiting for support, then anything left that touches a placed block above
                Schematic.Block next = null;
                for (Schematic.Block b : solids) {
                    if (pending.containsKey(key(b.x(), y, b.z())) && !isGravity(b.id())
                            && (placed.contains(key(b.x(), y + 1, b.z())))) { next = b; break; }
                }
                if (next == null) break;
                pending.remove(key(next.x(), y, next.z()));
                queue.add(next);
            }
            // 3) leftovers: floating blocks (no support in the schematic)
            for (Schematic.Block b : solids) {
                if (!pending.containsKey(key(b.x(), y, b.z()))) continue;
                if (isGravity(b.id())) {
                    gravityLate.add(b);
                } else {
                    floating++;
                    placeSolid(b, false, placed, steps);
                }
            }
            for (Schematic.Block b : gravityLate) {
                floating++;
                placeSolid(b, false, placed, steps);
            }
            // 4) attached blocks of this layer
            for (Schematic.Block b : attached) {
                String face = fixedFace(b);
                if (face == null) face = supportFace(b, y == groundY, placed);
                steps.add(new Step(b.x(), y, b.z(), b.id(), face, b.properties()));
                placed.add(key(b.x(), y, b.z()));
            }
        }
        if (floating > 0) {
            warnings.add(region.name() + ": " + floating + " blocks have nothing to stand on or attach to in the schematic");
        }
        return new Result(List.copyOf(steps), List.copyOf(warnings));
    }

    private static void placeSolid(Schematic.Block b, boolean ground, Set<Long> placed, List<Step> steps) {
        String face = fixedFace(b);
        if (face == null) face = supportFace(b, ground, placed);
        steps.add(new Step(b.x(), b.y(), b.z(), b.id(), face, b.properties()));
        placed.add(key(b.x(), b.y(), b.z()));
    }

    /** Face of an already placed neighbour to click: below first, then the sides, then above. */
    static String supportFace(Schematic.Block b, boolean ground, Set<Long> placed) {
        if (ground || placed.contains(key(b.x(), b.y() - 1, b.z()))) return "UP";
        for (int i = 0; i < SIDES.length; i++) {
            if (placed.contains(key(b.x() + SIDES[i][0], b.y(), b.z() + SIDES[i][2]))) return SIDE_FACE[i];
        }
        if (placed.contains(key(b.x(), b.y() + 1, b.z()))) return "DOWN";
        return "UP";
    }

    /** Rows along x, alternating direction every z, so the builder walks a snake instead of jumping back. */
    static Comparator<Schematic.Block> serpentine() {
        return Comparator.<Schematic.Block>comparingInt(Schematic.Block::z)
                .thenComparingInt(b -> (b.z() & 1) == 0 ? b.x() : -b.x());
    }
}
