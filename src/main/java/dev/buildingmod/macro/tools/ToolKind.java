package dev.buildingmod.macro.tools;

import java.util.ArrayList;
import java.util.List;

/** Tool families and their vanilla item ids, best tier first. Pure (no Minecraft classes). */
public enum ToolKind {
    PICKAXE("pickaxe"), AXE("axe"), SHOVEL("shovel"), HOE("hoe");

    /** Best first. Golden is fast but fragile and low tier, so it sits just above wooden. */
    static final String[] TIERS = {"netherite", "diamond", "iron", "copper", "stone", "golden", "wooden"};

    private final String suffix;

    ToolKind(String suffix) {
        this.suffix = suffix;
    }

    /** All item ids of this kind, best first, e.g. minecraft:netherite_pickaxe ... minecraft:wooden_pickaxe. */
    public List<String> itemIds() {
        List<String> out = new ArrayList<>(TIERS.length);
        for (String t : TIERS) out.add("minecraft:" + t + "_" + suffix);
        return out;
    }

    /** The kind of a tool item id, or null if it is not one of these tools. */
    public static ToolKind of(String itemId) {
        if (itemId == null) return null;
        for (ToolKind k : values()) {
            if (itemId.endsWith("_" + k.suffix) && itemId.startsWith("minecraft:")) {
                String tier = itemId.substring("minecraft:".length(), itemId.length() - k.suffix.length() - 1);
                for (String t : TIERS) if (t.equals(tier)) return k;
            }
        }
        return null;
    }

    /** 0 = best tier; larger = worse; Integer.MAX_VALUE if not a tool of this kind. */
    public int tierRank(String itemId) {
        List<String> ids = itemIds();
        int i = ids.indexOf(itemId);
        return i < 0 ? Integer.MAX_VALUE : i;
    }
}
