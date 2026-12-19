package dev.buildingmod.macro.craft;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CraftPlannerTest {
    static final String LOG = "minecraft:oak_log", BIRCH = "minecraft:birch_log", PLANKS = "minecraft:oak_planks",
            STICK = "minecraft:stick", TABLE = "minecraft:crafting_table", PICK = "minecraft:wooden_pickaxe";

    static CraftPlanner.Recipe r(String result, int n, boolean table, List<String>... slots) {
        return new CraftPlanner.Recipe(result, result, n, List.of(slots), table);
    }

    static final List<CraftPlanner.Recipe> RECIPES = List.of(
            r(PLANKS, 4, false, List.of(LOG)),
            r(STICK, 4, false, List.of(PLANKS), List.of(PLANKS)),
            r(TABLE, 1, false, List.of(PLANKS), List.of(PLANKS), List.of(PLANKS), List.of(PLANKS)),
            r(PICK, 1, true, List.of(PLANKS), List.of(PLANKS), List.of(PLANKS), List.of(STICK), List.of(STICK)));

    @Test
    void direct() {
        var p = new CraftPlanner(RECIPES).plan(PLANKS, 8, Map.of(LOG, 5));
        assertTrue(p.ok());
        assertEquals(1, p.steps().size());
        assertEquals(2, p.steps().get(0).times());
        assertFalse(p.needsTable());
    }

    @Test
    void recursiveIntermediates() {
        var p = new CraftPlanner(RECIPES).plan(PICK, 1, Map.of(LOG, 2));
        assertTrue(p.ok(), p.missing());
        assertEquals(PICK, p.steps().get(p.steps().size() - 1).recipe().result());
        assertTrue(p.needsTable());
        // 5 planks + 2 sticks (1 craft of sticks = 2 planks) -> 7 planks -> 2 logs
        int plankCrafts = p.steps().stream().filter(s -> s.recipe().result().equals(PLANKS)).mapToInt(CraftPlanner.Step::times).sum();
        assertEquals(2, plankCrafts);
    }

    @Test
    void missingBaseMaterial() {
        var p = new CraftPlanner(RECIPES).plan(TABLE, 1, Map.of());
        assertFalse(p.ok());
        assertEquals("oak_log", p.missing());
    }

    @Test
    void alternativesUseWhatWeHave() {
        var recipes = List.of(r(PLANKS, 4, false, List.of(LOG, BIRCH)));
        var p = new CraftPlanner(recipes).plan(PLANKS, 4, Map.of(BIRCH, 1));
        assertTrue(p.ok());
    }

    @Test
    void noRecipe() {
        var p = new CraftPlanner(RECIPES).plan("minecraft:diamond", 1, Map.of());
        assertFalse(p.ok());
        assertTrue(p.missing().contains("no recipe"));
    }

    @Test
    void cycleDoesNotLoop() {
        var recipes = List.of(r("a", 1, false, List.of("b")), r("b", 1, false, List.of("a")));
        assertFalse(new CraftPlanner(recipes).plan("a", 1, Map.of()).ok());
    }
}
