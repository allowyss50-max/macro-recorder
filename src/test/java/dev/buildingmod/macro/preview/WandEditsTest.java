package dev.buildingmod.macro.preview;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WandEditsTest {
    private static MacroProgram program() {
        return new MacroProgram("p", null, List.of(
                new Segment(0, new BlockPos(0, 64, 0), "minecraft:overworld", List.of()),
                new Segment(1, new BlockPos(500, 70, 500), "minecraft:overworld", List.of())), List.of(), 1);
    }

    @Test
    void movingOneSegmentLeavesTheOthersAlone() {
        MacroProgram p = WandEdits.moveTo(program(), 0, new BlockPos(10, 60, 10));
        assertEquals(new BlockPos(10, 60, 10), p.placements().get(0).origin());
        assertEquals(new BlockPos(500, 70, 500), p.placements().get(1).origin());
        assertEquals(2, p.placements().size());
    }

    @Test
    void rotateKeepsOriginAndWraps() {
        MacroProgram p = program();
        for (int k = 0; k < 3; k++) p = WandEdits.rotate(p, 1, true);
        assertEquals(Rotation.COUNTERCLOCKWISE_90, p.placements().get(1).rotation());
        p = WandEdits.rotate(p, 1, true);
        assertEquals(Rotation.NONE, p.placements().get(1).rotation());
        p = WandEdits.rotate(p, 1, false);
        assertEquals(Rotation.COUNTERCLOCKWISE_90, p.placements().get(1).rotation());
        assertEquals(new BlockPos(500, 70, 500), p.placements().get(1).origin());
    }

    @Test
    void nudgeAndReset() {
        MacroProgram p = WandEdits.nudge(program(), 0, 1, -2, 3);
        assertEquals(new BlockPos(1, 62, 3), p.placements().get(0).origin());
        p = WandEdits.rotate(p, 0, true);
        p = WandEdits.reset(p, 0);
        assertEquals(new BlockPos(0, 64, 0), p.placements().get(0).origin());
        assertEquals(Rotation.NONE, p.placements().get(0).rotation());
    }

    @Test
    void cycleWraps() {
        assertEquals(1, WandEdits.cycle(0, 3, true));
        assertEquals(0, WandEdits.cycle(2, 3, true));
        assertEquals(2, WandEdits.cycle(0, 3, false));
        assertEquals(0, WandEdits.cycle(5, 0, true));
    }

    @Test
    void stepFollowsLookDirection() {
        // yaw 0 = south (+Z); right of south is west (-X)
        assertArrayEquals(new int[]{0, 0, 1}, WandEdits.step(0f, WandEdits.Nudge.FORWARD));
        assertArrayEquals(new int[]{-1, 0, 0}, WandEdits.step(0f, WandEdits.Nudge.RIGHT));
        // yaw 180 = north (-Z); right is east (+X)
        assertArrayEquals(new int[]{0, 0, -1}, WandEdits.step(180f, WandEdits.Nudge.FORWARD));
        assertArrayEquals(new int[]{1, 0, 0}, WandEdits.step(-180f, WandEdits.Nudge.RIGHT));
        // yaw 90 = west (-X), yaw -90 = east (+X)
        assertArrayEquals(new int[]{-1, 0, 0}, WandEdits.step(90f, WandEdits.Nudge.FORWARD));
        assertArrayEquals(new int[]{1, 0, 0}, WandEdits.step(-90f, WandEdits.Nudge.FORWARD));
        assertArrayEquals(new int[]{0, 0, -1}, WandEdits.step(-90f, WandEdits.Nudge.LEFT));
        assertArrayEquals(new int[]{0, -1, 0}, WandEdits.step(33f, WandEdits.Nudge.DOWN));
    }
}
