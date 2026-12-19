package dev.buildingmod.macro.materials;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class MaterialMathTest {
    static final String OW = "minecraft:overworld";
    static final Function<String, String> SAME = id -> id.equals("minecraft:redstone_wire") ? "minecraft:redstone" : id;

    static MacroAction place(int x, int y, int z, String id) {
        return new MacroAction.PlaceBlock(0, new BlockPos(x, y, z), id, Direction.UP);
    }

    static MacroProgram program(List<MacroAction> actions, Placement pl, int reps) {
        Segment s = new Segment(0, new BlockPos(100, 64, 100), OW, actions);
        return new MacroProgram("p", null, List.of(s), pl == null ? List.of() : List.of(pl), reps);
    }

    @Test
    void countsPlacementsAndSkipsAlreadyPlaced() {
        MacroProgram p = program(List.of(
                place(0, 0, 0, "minecraft:stone"), place(1, 0, 0, "minecraft:stone"),
                place(2, 0, 0, "minecraft:oak_planks"), place(0, 1, 0, "minecraft:redstone_wire"),
                place(0, 0, 0, "minecraft:stone")), null, 5);
        // (101,64,100) already has stone in the world
        Set<BlockPos> placed = Set.of(new BlockPos(101, 64, 100));
        Map<String, Integer> req = MaterialMath.required(p, (d, pos, id) -> placed.contains(pos), SAME);
        assertEquals(Map.of("minecraft:stone", 1, "minecraft:oak_planks", 1, "minecraft:redstone", 1), req,
                "repetitions don't multiply a build; duplicate spot counted once");
    }

    @Test
    void placementIsAppliedBeforeTheWorldCheck() {
        MacroProgram p = program(List.of(place(1, 0, 0, "minecraft:stone")),
                new Placement(new BlockPos(0, 70, 0), Rotation.CLOCKWISE_90), 1);
        BlockPos expected = new BlockPos(0, 70, 0).offset(new BlockPos(1, 0, 0).rotate(Rotation.CLOCKWISE_90));
        Map<String, Integer> req = MaterialMath.required(p, (d, pos, id) -> pos.equals(expected), SAME);
        assertTrue(req.isEmpty());
    }

    @Test
    void loopsAndUsedItemsMultiplyByRepetitions() {
        MacroProgram p = program(List.of(
                place(0, 0, 0, "minecraft:cobblestone"),
                new MacroAction.BreakBlock(1, new BlockPos(0, 0, 0), "minecraft:cobblestone"),
                new MacroAction.UseItem(2, "minecraft:bread"),
                new MacroAction.UseItem(3, "")), null, 4);
        Map<String, Integer> req = MaterialMath.required(p, (d, pos, id) -> true, SAME);
        assertEquals(Map.of("minecraft:cobblestone", 4, "minecraft:bread", 4), req);
    }

    @Test
    void rowsShowCollectedAndMissing() {
        List<MaterialMath.Row> rows = MaterialMath.rows(
                Map.of("a", 100, "b", 10, "c", 5),
                Map.of("a", 20, "b", 10),
                Map.of("a", 30, "c", 50));
        assertEquals("a", rows.get(0).itemId());
        assertEquals(50, rows.get(0).collected());
        assertEquals(50, rows.get(0).missing());
        MaterialMath.Row c = rows.stream().filter(r -> r.itemId().equals("c")).findFirst().orElseThrow();
        assertEquals(5, c.collected());
        assertEquals(0, c.missing());
        assertEquals(50, MaterialMath.totalMissing(rows));
    }

    @Test
    void emptyProgram() {
        assertTrue(MaterialMath.required(new MacroProgram("x", null, List.of(), List.of(), 1), (d, p, i) -> false, SAME)
                .isEmpty());
    }

    @Test
    void statePropertiesAreIgnoredForCountingAndWorldCheck() {
        MacroProgram p = program(List.of(
                place(0, 0, 0, "minecraft:oak_stairs[facing=north,half=bottom]"),
                place(1, 0, 0, "minecraft:oak_stairs[facing=south,half=top]"),
                place(2, 0, 0, "minecraft:redstone_wire[power=0]")), null, 1);
        BlockPos done = new BlockPos(101, 64, 100);
        Map<String, Integer> req = MaterialMath.required(p,
                (d, pos, id) -> pos.equals(done) && id.equals("minecraft:oak_stairs"), SAME);
        assertEquals(Map.of("minecraft:oak_stairs", 1, "minecraft:redstone", 1), req);
    }
}
