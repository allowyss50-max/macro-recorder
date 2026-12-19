package dev.buildingmod.macro.inventory;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ChestMemoryTest {
    @Test
    void order() {
        ChestMemory m = new ChestMemory();
        String a = ChestMemory.key("o", 0, 0, 0), b = ChestMemory.key("o", 1, 0, 0),
                c = ChestMemory.key("o", 2, 0, 0), d = ChestMemory.key("o", 3, 0, 0);
        m.put(b, Map.of("minecraft:stone", 5));
        m.put(c, Map.of("minecraft:dirt", 5));
        // a unknown (nearest), b has it, c lacks it, d unknown
        List<String> o = m.order(List.of(a, b, c, d), List.of(), "minecraft:stone", Set.of());
        assertEquals(List.of(b, a, d), o);
        assertEquals(List.of(d, b, a), m.order(List.of(a, b, c, d), List.of(d), "minecraft:stone", Set.of()));
        assertEquals(List.of(a), m.order(List.of(a, b, c, d), List.of(), "minecraft:stone", Set.of(b, d)));
        // several staging chests: known-empty one (c) skipped, visited one skipped, order kept
        String far = ChestMemory.key("o", 99, 0, 0);
        assertEquals(List.of(far, b, a, d), m.order(List.of(a, b, c, d), List.of(far, c), "minecraft:stone", Set.of()));
        assertEquals(List.of(b, a, d), m.order(List.of(a, b, c, d), List.of(far), "minecraft:stone", Set.of(far)));
        assertNull(m.countOf(a, "minecraft:stone"));
        assertEquals(0, m.countOf(c, "minecraft:stone"));
    }
}
