package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ExecLogicTest {
    static MacroProgram program(List<Placement> placements, int reps) {
        Segment a = new Segment(0, new BlockPos(100, 64, 100), "minecraft:overworld", List.of(
                new MacroAction.MoveTo(5, new BlockPos(2, 0, 0)),
                new MacroAction.Command(10, "home farm", true)));
        Segment b = new Segment(1, new BlockPos(500, 70, -20), "minecraft:overworld", List.of(
                new MacroAction.BreakBlock(30, new BlockPos(1, 0, 0), "*")));
        return new MacroProgram("t", null, List.of(a, b), placements, reps);
    }

    @Test
    void eachSegmentStartsWithAWalkToItsOrigin() {
        List<Step> steps = Plan.repetition(program(List.of(), 1), 0);
        assertEquals(5, steps.size());
        assertTrue(steps.get(0).synthetic());
        assertEquals(BlockPos.ZERO, ((MacroAction.MoveTo) steps.get(0).action()).rel());
        assertTrue(steps.get(3).synthetic());
        assertEquals(1, steps.get(3).segment());
        assertEquals(30, steps.get(3).action().tick());
        assertEquals(-1, steps.get(0).index());
        assertEquals(0, steps.get(1).index());
        assertEquals(1, steps.get(2).index());
        assertEquals(0, steps.get(4).index());
    }

    @Test
    void waitFrames() {
        assertTrue(Plan.isWait(new Frame(10f, 20f, 3, new boolean[0], new int[0])));
        assertFalse(Plan.isWait(new Frame(0f, 0f, 0, new boolean[2], new int[2])));
        assertFalse(Plan.isWait(new Frame(0f, 0f, 0, new boolean[0], new int[1])));
    }

    @Test
    void onlyWorldChangingActionsAreClaimed() {
        assertTrue(Plan.isClaimable(new MacroAction.PlaceBlock(0, BlockPos.ZERO, "minecraft:stone", null)));
        assertTrue(Plan.isClaimable(new MacroAction.BreakBlock(0, BlockPos.ZERO, "*")));
        assertFalse(Plan.isClaimable(new MacroAction.MoveTo(0, BlockPos.ZERO)));
        assertFalse(Plan.isClaimable(new MacroAction.Command(0, "home", true)));
    }

    @Test
    void dryRunMissing() {
        var missing = Plan.missing(
                java.util.Map.of("minecraft:cobblestone", 64, "minecraft:oak_planks", 10, "minecraft:glass", 4),
                java.util.Map.of("minecraft:cobblestone", 52, "minecraft:glass", 9));
        assertEquals(java.util.Map.of("minecraft:cobblestone", 12, "minecraft:oak_planks", 10), missing);
        assertEquals("12 cobblestone, 10 oak_planks", Plan.describeMissing(missing, 4));
        assertEquals("12 cobblestone, +1 more", Plan.describeMissing(missing, 1));
        assertTrue(Plan.missing(java.util.Map.of("a", 1), java.util.Map.of("a", 1)).isEmpty());
        assertTrue(Plan.missing(null, null).isEmpty());
    }

    @Test
    void missingPlacementUsesRecordedOrigin() {
        Placement p = Plan.placementFor(program(null, 1), 1);
        assertEquals(new BlockPos(500, 70, -20), p.origin());
        assertEquals(Rotation.NONE, p.rotation());
    }

    @Test
    void movedSegmentDoesNotMoveTheOthers() {
        Placement moved = new Placement(new BlockPos(0, 64, 0), Rotation.CLOCKWISE_90);
        MacroProgram prog = program(java.util.Arrays.asList(moved, null), 1);
        List<Step> steps = Plan.repetition(prog, 0);
        assertEquals(moved, steps.get(1).placement());
        assertEquals(new BlockPos(500, 70, -20), steps.get(4).placement().origin());
        // rel (2,0,0) rotated 90° clockwise -> (0,0,2)
        assertEquals(new BlockPos(0, 64, 2), steps.get(1).placement().toWorld(new BlockPos(2, 0, 0)));
    }

    @Test
    void repetitions() {
        assertEquals(3, Plan.repetitions(program(List.of(), 3), 1, false));
        assertEquals(4, Plan.repetitions(program(List.of(), 0), 4, false));
        assertEquals(Integer.MAX_VALUE, Plan.repetitions(program(List.of(), 3), 1, true));
        assertEquals(Integer.MAX_VALUE, Plan.repetitions(program(List.of(), 0), 0, false));
    }

    @Test
    void geometry() {
        assertEquals(0f, Geometry.yawTo(0, 1), 1e-4);    // south
        assertEquals(90f, Geometry.yawTo(-1, 0), 1e-4);  // west
        assertEquals(-90f, Geometry.yawTo(1, 0), 1e-4);  // east
        assertEquals(90f, Geometry.pitchTo(0, -1, 0), 1e-4); // straight down
        assertEquals(-170f, Geometry.wrapDegrees(190f), 1e-4);
        assertEquals(175f, Geometry.approach(170f, -170f, 5f), 1e-4);
        assertEquals(90f, Plan.yawOffset(Rotation.CLOCKWISE_90));
    }

    @Test
    void eta() {
        assertEquals(-1, Eta.remainingTicks(10, 0.5));
        assertEquals(-1, Eta.remainingTicks(1000, 0.01));
        assertEquals(300, Eta.remainingTicks(100, 0.25));
        assertEquals(0, Eta.remainingTicks(100, 1.0));
        assertEquals("1:05", Eta.format(65 * 20));
        assertEquals("1:00:01", Eta.format(3601 * 20));
        assertEquals("--:--", Eta.format(-1));
        assertEquals("[█████░░░░░]", Eta.bar(0.5, 10));
    }
}
