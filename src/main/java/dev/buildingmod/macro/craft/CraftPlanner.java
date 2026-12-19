package dev.buildingmod.macro.craft;

import java.util.*;

/**
 * Pure logic: turns "I need N of item X" into an ordered list of crafts, crafting missing ingredients
 * first (recursively, depth-limited, no cycles). Ingredients are picked greedily per slot: the
 * alternative we have most of, else one we can craft. No Minecraft imports: unit-tested.
 */
final class CraftPlanner {
    static final int MAX_DEPTH = 6;

    /** A crafting recipe as the planner sees it. slots: one list of acceptable item ids per non-empty grid slot. */
    record Recipe(Object handle, String result, int resultCount, List<List<String>> slots, boolean needsTable) {}

    /** One craft: run `recipe` `times` times. */
    record Step(Recipe recipe, int times) {}

    record Plan(List<Step> steps, String missing) {
        boolean ok() { return missing == null; }
        boolean needsTable() {
            for (Step s : steps) if (s.recipe().needsTable()) return true;
            return false;
        }
    }

    private final Map<String, List<Recipe>> byResult = new HashMap<>();

    CraftPlanner(Collection<Recipe> recipes) {
        for (Recipe r : recipes) byResult.computeIfAbsent(r.result(), k -> new ArrayList<>()).add(r);
    }

    boolean hasRecipe(String itemId) {
        return byResult.containsKey(itemId);
    }

    /** Plan `count` more of itemId on top of what `have` already holds. have is not modified. */
    Plan plan(String itemId, int count, Map<String, Integer> have) {
        Map<String, Integer> inv = new HashMap<>(have);
        List<Step> steps = new ArrayList<>();
        // we want count MORE than we have now
        inv.merge(itemId, 0, Integer::sum);
        int target = inv.get(itemId) + count;
        String missing = make(itemId, target, inv, steps, new HashSet<>(), 0);
        return new Plan(steps, missing);
    }

    /** Make sure inv holds at least `target` of item, appending crafts. Returns null or what is missing. */
    private String make(String item, int target, Map<String, Integer> inv, List<Step> steps, Set<String> stack, int depth) {
        int have = inv.getOrDefault(item, 0);
        if (have >= target) return null;
        List<Recipe> rs = byResult.get(item);
        if (rs == null || rs.isEmpty()) return short_(item) + " (no recipe)";
        if (depth >= MAX_DEPTH || stack.contains(item)) return short_(item);
        stack.add(item);
        String firstMissing = null;
        try {
            for (Recipe r : rs) {
                int times = (target - have + r.resultCount() - 1) / r.resultCount();
                Map<String, Integer> trial = new HashMap<>(inv);
                List<Step> trialSteps = new ArrayList<>();
                String miss = null;
                for (int t = 0; t < times && miss == null; t++) {
                    for (List<String> alts : r.slots()) {
                        String pick = pickAlternative(alts, trial);
                        String subMiss = null;
                        if (pick == null) {
                            // nothing on hand: try to craft the first alternative that has a recipe
                            for (String alt : alts) {
                                if (!byResult.containsKey(alt)) continue;
                                List<Step> sub = new ArrayList<>();
                                Map<String, Integer> subInv = new HashMap<>(trial);
                                String m = make(alt, 1, subInv, sub, stack, depth + 1);
                                if (m == null) {
                                    trial = subInv;
                                    trialSteps.addAll(sub);
                                    pick = alt;
                                    break;
                                }
                                if (subMiss == null) subMiss = m;
                            }
                        }
                        if (pick == null) {
                            // report the base material, not the intermediate we failed to make
                            miss = subMiss != null ? subMiss : alts.isEmpty() ? "?" : short_(alts.get(0));
                            break;
                        }
                        trial.merge(pick, -1, Integer::sum);
                    }
                    if (miss == null) trial.merge(item, r.resultCount(), Integer::sum);
                }
                if (miss == null) {
                    inv.clear();
                    inv.putAll(trial);
                    steps.addAll(merge(trialSteps));
                    steps.add(new Step(r, times));
                    return null;
                }
                if (firstMissing == null) firstMissing = miss;
            }
        } finally {
            stack.remove(item);
        }
        return firstMissing;
    }

    private static String pickAlternative(List<String> alts, Map<String, Integer> inv) {
        String best = null;
        int bestN = 0;
        for (String a : alts) {
            int n = inv.getOrDefault(a, 0);
            if (n > bestN) {
                best = a;
                bestN = n;
            }
        }
        return best;
    }

    /** Neighbouring identical sub-crafts (made one at a time while planning) become one step. */
    private static List<Step> merge(List<Step> in) {
        List<Step> out = new ArrayList<>();
        for (Step s : in) {
            if (!out.isEmpty() && out.get(out.size() - 1).recipe() == s.recipe()) {
                Step last = out.remove(out.size() - 1);
                out.add(new Step(s.recipe(), last.times() + s.times()));
            } else {
                out.add(s);
            }
        }
        return out;
    }

    static String short_(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }
}
