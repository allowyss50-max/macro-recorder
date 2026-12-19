package dev.buildingmod.macro.inventory;

import java.util.function.IntPredicate;

/**
 * Pure logic: decides how to get an item into the hand. Slots use Inventory indexing:
 * 0-8 hotbar, 9-35 main inventory. No Minecraft imports, so it is unit-tested.
 */
final class HotbarPlanner {
    private HotbarPlanner() {}

    /** What to do. kind SELECT: select hotbarSlot. SWAP: move inventory slot `from` into hotbarSlot, then select it. */
    record Plan(Kind kind, int from, int hotbarSlot) {
        enum Kind { ALREADY_SELECTED, SELECT, SWAP, NOT_FOUND }
        static final Plan NOT_FOUND = new Plan(Kind.NOT_FOUND, -1, -1);
    }

    /**
     * @param ids       item id per inventory slot 0..35 ("" or null = empty)
     * @param selected  currently selected hotbar slot
     * @param wanted    item id to hold
     * @param protectedSlot hotbar slots we should avoid overwriting (tools, food, weapons) when possible
     */
    static Plan plan(String[] ids, int selected, String wanted, IntPredicate protectedSlot) {
        if (wanted == null || wanted.isEmpty()) return Plan.NOT_FOUND;
        if (selected >= 0 && selected < 9 && wanted.equals(ids[selected])) {
            return new Plan(Plan.Kind.ALREADY_SELECTED, selected, selected);
        }
        for (int i = 0; i < 9; i++) {
            if (wanted.equals(ids[i])) return new Plan(Plan.Kind.SELECT, i, i);
        }
        int from = -1;
        for (int i = 9; i < Math.min(36, ids.length); i++) {
            if (wanted.equals(ids[i])) { from = i; break; }
        }
        if (from < 0) return Plan.NOT_FOUND;
        return new Plan(Plan.Kind.SWAP, from, targetHotbarSlot(ids, selected, protectedSlot));
    }

    /**
     * The selected slot when it is empty (the stack in hand just ran out: the refill goes back where it was,
     * so the hand never jumps to another slot), then another empty slot, then the selected slot, then the
     * first unprotected one, else the selected slot anyway.
     */
    static int targetHotbarSlot(String[] ids, int selected, IntPredicate protectedSlot) {
        if (selected >= 0 && selected < 9 && isEmpty(ids[selected])) return selected;
        for (int i = 0; i < 9; i++) if (isEmpty(ids[i])) return i;
        if (selected >= 0 && selected < 9 && !protectedSlot.test(selected)) return selected;
        for (int i = 0; i < 9; i++) if (!protectedSlot.test(i)) return i;
        return selected >= 0 && selected < 9 ? selected : 8;
    }

    /** Index of the best tool, or -1 if nothing beats the bare hand. speeds[i] <= 1 means "no better than hand". */
    static int bestTool(float[] speeds, boolean[] correctForDrops, boolean[] usable) {
        int best = -1;
        float bestScore = 1.0f;
        for (int i = 0; i < speeds.length; i++) {
            if (!usable[i]) continue;
            // a tool that gives drops always wins over one that doesn't
            float score = speeds[i] + (correctForDrops[i] ? 1000f : 0f);
            if (score > bestScore + 1e-4f) {
                best = i;
                bestScore = score;
            }
        }
        if (best >= 0 && speeds[best] <= 1.0f && !correctForDrops[best]) return -1;
        return best;
    }

    static boolean isEmpty(String id) {
        return id == null || id.isEmpty() || id.equals("minecraft:air");
    }
}
