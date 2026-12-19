package dev.buildingmod.macro.drill;

import java.util.List;
import java.util.Locale;

/**
 * A server's custom tool, set up by the player in "Special tools":
 * <ul>
 *   <li>itemId: the item it is made from, e.g. "minecraft:diamond_pickaxe" ("" = any item)</li>
 *   <li>match: text its name, lore or item data must contain, e.g. "Drill" ("" = any item of that id)</li>
 *   <li>size: blocks it breaks per side, around the mined block: 1 (normal), 3 (3x3x3) or 5 (5x5x5)</li>
 *   <li>instamine: breaks blocks at once</li>
 * </ul>
 * Pure logic (no Minecraft classes) so matching is unit-tested.
 */
public record SpecialTool(String itemId, String match, int size, boolean instamine) {
    public SpecialTool {
        itemId = itemId == null ? "" : itemId.trim();
        match = match == null ? "" : match.trim();
        size = size >= 5 ? 5 : size >= 3 ? 3 : 1;
    }

    /** Breaks more than the mined block. */
    public boolean isArea() {
        return size > 1;
    }

    /** "3×3×3 drill", "Instamine", "5×5×5 drill, instamine". */
    public String kind() {
        String k = size > 1 ? size + "×" + size + "×" + size + " drill" : "";
        if (instamine) k = k.isEmpty() ? "Instamine" : k + ", instamine";
        return k.isEmpty() ? "Normal tool" : k;
    }

    /**
     * Does an item match? texts = its name, lore lines and item data as text (colour codes are ignored,
     * upper/lower case too).
     */
    public boolean matches(String stackItemId, List<String> texts) {
        if (!itemId.isEmpty() && !itemId.equals(stackItemId)) return false;
        if (match.isEmpty()) return !itemId.isEmpty(); // a rule with neither would match everything
        String want = clean(match);
        for (String t : texts) if (t != null && clean(t).contains(want)) return true;
        return false;
    }

    /** Lower case without Minecraft colour codes (§a, §l...). */
    static String clean(String s) {
        return s.replaceAll("§.", "").toLowerCase(Locale.ROOT);
    }
}
