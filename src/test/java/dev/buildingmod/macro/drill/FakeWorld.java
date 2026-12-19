package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.v4.AreaMath;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A tiny world for tests: cells not set are air; "water", "chest", "bedrock" are special; unloaded cells too. */
public class FakeWorld implements BreakRules.Cells {
    public final Map<Long, String> blocks = new HashMap<>();
    public final Set<Long> unloaded = new HashSet<>();

    public FakeWorld set(int x, int y, int z, String id) {
        blocks.put(AreaMath.key(x, y, z), id);
        return this;
    }

    /** Fills a box (inclusive) with a block. */
    public FakeWorld fill(int x1, int y1, int z1, int x2, int y2, int z2, String id) {
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) set(x, y, z, id);
        return this;
    }

    @Override public boolean loaded(long c) { return !unloaded.contains(c); }
    @Override public boolean air(long c) { return !blocks.containsKey(c); }
    @Override public boolean liquid(long c) { return "minecraft:water".equals(blocks.get(c)); }
    @Override public boolean blockEntity(long c) { return "minecraft:chest".equals(blocks.get(c)); }
    @Override public String baseId(long c) { return blocks.getOrDefault(c, "minecraft:air"); }
    @Override public boolean unbreakable(long c) { return "minecraft:bedrock".equals(blocks.get(c)); }
}
