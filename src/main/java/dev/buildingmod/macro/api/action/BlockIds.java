package dev.buildingmod.macro.api.action;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Convention for PlaceBlock.blockId: "namespace:block" optionally followed by block-state properties,
 * e.g. "minecraft:oak_stairs[facing=north,half=bottom]". Producers (schematic import, extractor) MAY add
 * properties; every consumer must use these helpers instead of comparing the raw string.
 * Item for a block: use the registry (Block.asItem()) on baseId (wall_torch -> torch, redstone_wire -> redstone).
 */
public final class BlockIds {
    private BlockIds() {}

    public static String baseId(String blockId) {
        int i = blockId.indexOf('[');
        return i < 0 ? blockId : blockId.substring(0, i);
    }

    public static Map<String, String> props(String blockId) {
        Map<String, String> m = new LinkedHashMap<>();
        int i = blockId.indexOf('[');
        if (i < 0 || !blockId.endsWith("]")) return m;
        for (String kv : blockId.substring(i + 1, blockId.length() - 1).split(",")) {
            int e = kv.indexOf('=');
            if (e > 0) m.put(kv.substring(0, e).trim(), kv.substring(e + 1).trim());
        }
        return m;
    }

    public static String withProps(String baseId, Map<String, String> props) {
        if (props.isEmpty()) return baseId;
        StringBuilder sb = new StringBuilder(baseId).append('[');
        props.forEach((k, v) -> sb.append(k).append('=').append(v).append(','));
        sb.setLength(sb.length() - 1);
        return sb.append(']').toString();
    }
}
