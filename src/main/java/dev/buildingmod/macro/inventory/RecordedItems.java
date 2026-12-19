package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.action.CapturedEvent;

import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/**
 * Pure logic (unit-tested): which item the recording had in the hand on the ticks where it placed a
 * block or used an item. Timeline playback uses it to make sure the recorded hotbar slot holds that item
 * when the click is replayed (a stack that ran out, a different inventory layout, a loop).
 *
 * Public so the creative-items workstream can share it (in creative the item comes from the creative
 * inventory instead of the main inventory).
 */
public final class RecordedItems {
    /** Event types that need an item in the hand (PLACE ids are blocks, mapped to their item). */
    static final String PLACE = "PLACE", USE_BLOCK = "USE_BLOCK", USE_ITEM = "USE_ITEM";

    private final NavigableMap<Integer, String> byTick;

    private RecordedItems(NavigableMap<Integer, String> byTick) {
        this.byTick = byTick;
    }

    public static final RecordedItems NONE = new RecordedItems(new TreeMap<>());

    /**
     * @param events  the recording's world events
     * @param itemFor block id (maybe with state props, maybe wall_torch) to item id; applied to PLACE ids
     */
    public static RecordedItems of(List<CapturedEvent> events, UnaryOperator<String> itemFor) {
        TreeMap<Integer, String> m = new TreeMap<>();
        if (events == null) return new RecordedItems(m);
        for (CapturedEvent e : events) {
            if (e == null || e.tick() < 0 || e.id() == null || e.id().isEmpty()) continue;
            String item;
            if (PLACE.equals(e.type())) item = itemFor.apply(e.id());
            else if (USE_BLOCK.equals(e.type()) || USE_ITEM.equals(e.type())) item = e.id();
            else continue;
            if (item == null || item.isEmpty() || item.equals("minecraft:air")) continue;
            m.putIfAbsent(e.tick(), item); // first click of a tick wins (main hand)
        }
        return new RecordedItems(m);
    }

    /** Item the recording used at this tick, or null. */
    public String at(int tick) {
        return byTick.get(tick);
    }

    /** The next tick in (from, to] that uses an item, or null. */
    public Map.Entry<Integer, String> nextAfter(int from, int to) {
        Map.Entry<Integer, String> e = byTick.higherEntry(from);
        return e == null || e.getKey() > to ? null : e;
    }

    /** True if `itemId` is used at any tick in [from, to]. */
    public boolean usedBetween(String itemId, int from, int to) {
        if (itemId == null || itemId.isEmpty() || from > to) return false;
        for (String v : byTick.subMap(from, true, to, true).values()) if (itemId.equals(v)) return true;
        return false;
    }

    public boolean isEmpty() {
        return byTick.isEmpty();
    }

    /**
     * Inventory slot (0..35, never {@code target}) to take `wanted` from: the biggest stack, main
     * inventory before hotbar on a tie (other hotbar slots may be in use by the recording). -1 if none.
     */
    static int source(String[] ids, int[] counts, int target, String wanted) {
        int best = -1;
        for (int i = 0; i < Math.min(36, ids.length); i++) {
            if (i == target || !wanted.equals(ids[i])) continue;
            if (best < 0 || counts[i] > counts[best] || (counts[i] == counts[best] && best < 9 && i >= 9)) best = i;
        }
        return best;
    }
}
