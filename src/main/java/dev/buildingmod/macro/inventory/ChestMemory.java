package dev.buildingmod.macro.inventory;

import java.util.*;

/**
 * Pure logic: what we last saw inside each container (key = "dimension|x|y|z"), remembered for this
 * game session. Filled whenever a container screen is open, by the player or by us.
 */
final class ChestMemory {
    private final Map<String, Map<String, Integer>> contents = new HashMap<>();

    static String key(String dimension, int x, int y, int z) {
        return dimension + "|" + x + "|" + y + "|" + z;
    }

    void put(String key, Map<String, Integer> itemCounts) {
        contents.put(key, new HashMap<>(itemCounts));
    }

    /** null = never seen. */
    Integer countOf(String key, String itemId) {
        Map<String, Integer> m = contents.get(key);
        if (m == null) return null;
        return m.getOrDefault(itemId, 0);
    }

    void forget(String key) {
        contents.remove(key);
    }

    void clear() {
        contents.clear();
    }

    /**
     * Visit order for an item: the configured staging chests first (as given, nearest first, skipping
     * ones known to be empty of it), then containers known to hold it, then never-opened ones by
     * distance. Containers known to be without it are skipped.
     *
     * @param candidates keys of containers in range, sorted by distance (nearest first)
     * @param preferred  configured chests for this item, nearest first
     * @param visited    keys already tried during this resupply
     */
    List<String> order(List<String> candidates, List<String> preferred, String itemId, Set<String> visited) {
        List<String> out = new ArrayList<>();
        for (String k : preferred) {
            if (visited.contains(k) || out.contains(k)) continue;
            Integer c = countOf(k, itemId);
            if (c != null && c == 0) continue;
            out.add(k);
        }
        List<String> known = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String k : candidates) {
            if (visited.contains(k) || out.contains(k)) continue;
            Integer c = countOf(k, itemId);
            if (c == null) unknown.add(k);
            else if (c > 0) known.add(k);
        }
        out.addAll(known);
        out.addAll(unknown);
        return out;
    }
}
