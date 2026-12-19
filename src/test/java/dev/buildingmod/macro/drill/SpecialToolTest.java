package dev.buildingmod.macro.drill;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpecialToolTest {
    @Test
    void matchesNameOrLoreIgnoringColoursAndCase() {
        SpecialTool t = new SpecialTool("minecraft:diamond_pickaxe", "drill 3x3", 3, false);
        assertTrue(t.matches("minecraft:diamond_pickaxe", List.of("§6§lDrill 3x3", "§7Mines a cube")));
        assertTrue(t.matches("minecraft:diamond_pickaxe", List.of("Pickaxe", "§7DRILL 3X3 tier II")));
        assertFalse(t.matches("minecraft:diamond_pickaxe", List.of("Drill 5x5")));
        assertFalse(t.matches("minecraft:netherite_pickaxe", List.of("Drill 3x3")), "other item type");
    }

    @Test
    void emptyRuleMatchesNothing() {
        assertFalse(new SpecialTool("", "", 3, false).matches("minecraft:stick", List.of("x")));
        assertTrue(new SpecialTool("minecraft:golden_pickaxe", "", 1, true).matches("minecraft:golden_pickaxe", List.of()));
        assertTrue(new SpecialTool("", "insta", 1, true).matches("minecraft:stick", List.of("{tag:\"instamine\"}")));
    }

    @Test
    void sizesAndNames() {
        assertEquals(5, new SpecialTool("a", "", 9, false).size());
        assertEquals(3, new SpecialTool("a", "", 4, false).size());
        assertEquals(1, new SpecialTool("a", "", 0, true).size());
        assertEquals("5×5×5 drill, instamine", new SpecialTool("a", "", 5, true).kind());
        assertEquals("Instamine", new SpecialTool("a", "", 1, true).kind());
        assertTrue(new SpecialTool("a", "", 3, false).isArea());
    }
}
