package dev.buildingmod.macro.schematic;

import java.util.List;
import java.util.Map;

/** A parsed .litematic: name plus its regions. Pure data (no Minecraft classes). */
public record Schematic(String name, String author, List<Region> regions) {

    /**
     * One region. (minX, minY, minZ) = its lowest corner relative to the schematic origin;
     * blocks are all non-air blocks with coordinates relative to that corner (0..size-1).
     */
    public record Region(String name, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, List<Block> blocks) {}

    /** id like "minecraft:oak_stairs"; properties like {facing=north, half=top}. */
    public record Block(int x, int y, int z, String id, Map<String, String> properties) {
        public String prop(String key) {
            return properties.getOrDefault(key, "");
        }
    }

    public int blockCount() {
        int n = 0;
        for (Region r : regions) n += r.blocks().size();
        return n;
    }
}
