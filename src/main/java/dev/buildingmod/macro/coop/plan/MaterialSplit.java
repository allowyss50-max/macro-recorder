package dev.buildingmod.macro.coop.plan;

import java.util.*;

/**
 * Material sharing: what each member needs for its own queue, and which chest each member should restock from so
 * members do not fight over the same chest. Chests are identified by any string key (e.g. "x,y,z").
 */
public final class MaterialSplit {
    private MaterialSplit() {}

    /** itemId -> count still needed by each member (placements only). */
    public static Map<String, Map<String, Integer>> needs(Plan plan, Set<String> doneKeys) {
        Map<String, Map<String, Integer>> out = new LinkedHashMap<>();
        plan.queues.forEach((m, q) -> {
            Map<String, Integer> n = new TreeMap<>();
            for (Job j : q) {
                if (j.kind() == Job.Kind.PLACE && j.itemId() != null && !doneKeys.contains(j.claimKey())) {
                    n.merge(dev.buildingmod.macro.api.action.BlockIds.baseId(j.itemId()), 1, Integer::sum); // no state props
                }
            }
            out.put(m, n);
        });
        return out;
    }

    /** One assignment: member takes `count` of item from chest. */
    public record Take(String member, String chest, String itemId, int count) {}

    /**
     * Assign chest stock to members. Each member first gets chests nobody else was given (fewest shared chests),
     * the biggest need is served first, and no chest is promised more than it holds.
     *
     * @param needs  member -> itemId -> missing count (after their own inventory)
     * @param stock  chest -> itemId -> count (as last seen)
     */
    public static List<Take> allocate(Map<String, Map<String, Integer>> needs, Map<String, Map<String, Integer>> stock) {
        Map<String, Map<String, Integer>> left = new LinkedHashMap<>();
        stock.forEach((c, items) -> left.put(c, new HashMap<>(items)));
        Map<String, Set<String>> chestUsers = new HashMap<>();
        List<Take> out = new ArrayList<>();

        record Need(String member, String item, int count) {}
        List<Need> all = new ArrayList<>();
        needs.forEach((m, items) -> items.forEach((i, c) -> { if (c > 0) all.add(new Need(m, i, c)); }));
        all.sort(Comparator.comparingInt((Need n) -> -n.count()).thenComparing(Need::member).thenComparing(Need::item));

        for (Need n : all) {
            int want = n.count();
            List<String> chests = new ArrayList<>();
            for (var e : left.entrySet()) if (e.getValue().getOrDefault(n.item(), 0) > 0) chests.add(e.getKey());
            // Prefer chests this member already uses, then unused chests, then the least shared; then the fullest.
            chests.sort(Comparator.comparingInt((String c) -> {
                Set<String> u = chestUsers.getOrDefault(c, Set.of());
                return u.contains(n.member()) ? 0 : u.isEmpty() ? 1 : 1 + u.size();
            }).thenComparingInt(c -> -left.get(c).get(n.item())).thenComparing(c -> c));
            for (String c : chests) {
                if (want == 0) break;
                int have = left.get(c).get(n.item());
                int take = Math.min(have, want);
                left.get(c).put(n.item(), have - take);
                want -= take;
                chestUsers.computeIfAbsent(c, q -> new HashSet<>()).add(n.member());
                out.add(new Take(n.member(), c, n.item(), take));
            }
        }
        return out;
    }
}
