package dev.buildingmod.macro.editor;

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

import static org.junit.jupiter.api.Assertions.*;

class ProgramEditsTest {
    static final BlockPos O = new BlockPos(100, 64, 100);

    static MacroAction.PlaceBlock place(int x, int y, int z, String id) {
        return new MacroAction.PlaceBlock(0, new BlockPos(x, y, z), "minecraft:" + id, Direction.UP);
    }

    static MacroAction.MoveTo move(int x, int y, int z) {
        return new MacroAction.MoveTo(0, new BlockPos(x, y, z));
    }

    static MacroProgram program(List<MacroAction>... segs) {
        List<Segment> s = new java.util.ArrayList<>();
        for (int i = 0; i < segs.length; i++) s.add(new Segment(i, O.offset(i * 1000, 0, 0), "minecraft:overworld", segs[i]));
        return new MacroProgram("p", null, s, null, 1);
    }

    @Test
    void deleteInsertReplaceMove() {
        MacroProgram p = program(List.of(move(0, 0, 0), place(1, 0, 0, "stone"), place(2, 0, 0, "dirt")));
        p = ProgramEdits.delete(p, 0, 1, 1);
        assertEquals(2, p.segments().get(0).actions().size());
        p = ProgramEdits.insert(p, 0, 0, List.of(place(9, 9, 9, "glass")));
        assertEquals(place(9, 9, 9, "glass"), p.segments().get(0).actions().get(0));
        p = ProgramEdits.move(p, 0, 0, 0, 5);
        assertEquals(place(9, 9, 9, "glass"), p.segments().get(0).actions().get(2));
        p = ProgramEdits.replace(p, 0, 2, move(1, 1, 1));
        assertEquals(move(1, 1, 1), p.segments().get(0).actions().get(2));
        assertEquals(1, p.placements().size());
        assertThrows(IllegalArgumentException.class, () -> ProgramEdits.delete(program(List.of()), 0, 0, 0));
    }

    @Test
    void repeatMakesAWall() {
        MacroProgram p = program(List.of(place(0, 0, 0, "stone"), place(1, 0, 0, "stone")));
        p = ProgramEdits.repeat(p, 0, 0, 1, 3, 0, 1, 0);
        List<MacroAction> a = p.segments().get(0).actions();
        assertEquals(6, a.size());
        assertEquals(new BlockPos(1, 2, 0), ProgramEdits.relOf(a.get(5)));
        assertEquals(Map.of("minecraft:stone", 6), ProgramEdits.materials(p));
    }

    @Test
    void mirrorAndRotateFlipFacesAndPositions() {
        MacroProgram p = program(List.of(new MacroAction.PlaceBlock(0, new BlockPos(2, 0, 3), "minecraft:stone", Direction.EAST)));
        MacroAction.PlaceBlock m = (MacroAction.PlaceBlock) ProgramEdits.mirror(p, 0, ProgramEdits.Axis.X).segments().get(0).actions().get(0);
        assertEquals(new BlockPos(-2, 0, 3), m.rel());
        assertEquals(Direction.WEST, m.face());
        MacroAction.PlaceBlock r = (MacroAction.PlaceBlock) ProgramEdits.rotate(p, 0, Rotation.CLOCKWISE_90).segments().get(0).actions().get(0);
        assertEquals(new BlockPos(-3, 0, 2), r.rel());
        assertEquals(Direction.SOUTH, r.face());
    }

    @Test
    void replaceIdEverywhereOrInOneSegment() {
        MacroProgram p = program(List.of(place(0, 0, 0, "cobblestone")), List.of(place(0, 0, 0, "cobblestone")));
        MacroProgram all = ProgramEdits.replaceId(p, -1, "cobblestone", "stone");
        assertEquals("minecraft:stone", ((MacroAction.PlaceBlock) all.segments().get(1).actions().get(0)).blockId());
        MacroProgram one = ProgramEdits.replaceId(p, 0, "minecraft:cobblestone", "stone");
        assertEquals("minecraft:cobblestone", ((MacroAction.PlaceBlock) one.segments().get(1).actions().get(0)).blockId());
    }

    @Test
    void splitKeepsWorldPositionsAndMergeUndoesIt() {
        MacroProgram p = program(List.of(move(0, 0, 0), place(1, 0, 0, "stone"), move(5, 0, 5), place(6, 0, 5, "stone")));
        p = new MacroProgram("p", null, p.segments(), List.of(new Placement(new BlockPos(0, 70, 0), Rotation.CLOCKWISE_90)), 1);
        BlockPos before = p.placements().get(0).toWorld(new BlockPos(6, 0, 5));
        MacroProgram split = ProgramEdits.split(p, 0, 3);
        assertEquals(2, split.segments().size());
        assertEquals(1, split.segments().get(1).index());
        assertEquals(new BlockPos(1, 0, 0), ProgramEdits.relOf(split.segments().get(1).actions().get(0)));
        assertEquals(before, split.placements().get(1).toWorld(new BlockPos(1, 0, 0)));
        assertEquals(O.offset(5, 0, 5), split.segments().get(1).recordedOrigin());
        MacroProgram merged = ProgramEdits.merge(split, 0);
        assertEquals(p.segments().get(0).actions(), merged.segments().get(0).actions());
    }

    @Test
    void segmentOpsAndSplice() {
        MacroProgram p = program(List.of(move(0, 0, 0)), List.of(move(1, 1, 1)));
        assertEquals(3, ProgramEdits.duplicateSegment(p, 0).segments().size());
        MacroProgram swapped = ProgramEdits.moveSegment(p, 0, 1);
        assertEquals(move(1, 1, 1), swapped.segments().get(0).actions().get(0));
        assertEquals(O.offset(1000, 0, 0), swapped.placements().get(0).origin());
        assertEquals(1, ProgramEdits.deleteSegment(p, 1).segments().size());
        MacroProgram spliced = ProgramEdits.splice(p, program(List.of(move(7, 7, 7))), 0);
        assertEquals(3, spliced.segments().size());
        assertEquals(move(7, 7, 7), spliced.segments().get(1).actions().get(0));
    }

    @Test
    void tearDownBreaksPlacedBlocksInReverse() {
        MacroProgram p = program(List.of(move(0, 0, 0), place(1, 0, 0, "stone"), place(2, 0, 0, "dirt")));
        MacroProgram t = ProgramEdits.tearDown(p, 0);
        List<MacroAction> a = t.segments().get(1).actions();
        assertEquals(List.of(move(0, 0, 0), new MacroAction.BreakBlock(0, new BlockPos(2, 0, 0), "minecraft:dirt"),
                new MacroAction.BreakBlock(0, new BlockPos(1, 0, 0), "minecraft:stone")), a);
    }

    @Test
    void waitTrimStripAndCleanup() {
        MacroProgram p = program(List.of(move(0, 0, 0), move(0, 0, 0)));
        MacroAction w = ProgramEdits.waitAction(p, 0, 2, 40, 10f, 5f);
        assertTrue(ActionText.isWait(w));
        assertEquals("wait 40", ActionText.format(w));
        p = ProgramEdits.insert(p, 0, 2, List.of(w));
        p = ProgramEdits.trimRaw(p, 0, 2, 10, 5);
        assertEquals(25, ((MacroAction.RawInput) p.segments().get(0).actions().get(2)).frames().size());
        assertEquals(2, ProgramEdits.stripRaw(p, -1).segments().get(0).actions().size());
        assertEquals(2, ProgramEdits.cleanup(p, 0).segments().get(0).actions().size());
    }

    @Test
    void turningAndMirroringTurnStairsAndLogs() {
        assertEquals("minecraft:oak_stairs[facing=west,half=top]",
                ProgramEdits.turnedId("minecraft:oak_stairs[facing=south,half=top]", Rotation.CLOCKWISE_90::rotate));
        assertEquals("minecraft:oak_log[axis=z]", ProgramEdits.turnedId("minecraft:oak_log[axis=x]", Rotation.CLOCKWISE_90::rotate));
        assertEquals("minecraft:oak_log[axis=y]", ProgramEdits.turnedId("minecraft:oak_log[axis=y]", Rotation.CLOCKWISE_90::rotate));
        assertEquals("minecraft:stone", ProgramEdits.turnedId("minecraft:stone", Rotation.CLOCKWISE_90::rotate));
        MacroProgram p = program(List.of(new MacroAction.PlaceBlock(0, new BlockPos(0, 0, 2), "minecraft:oak_stairs[facing=south]", Direction.UP)));
        MacroProgram r = ProgramEdits.rotate(p, 0, Rotation.CLOCKWISE_90);
        assertEquals("minecraft:oak_stairs[facing=west]",
                ((MacroAction.PlaceBlock) r.segments().get(0).actions().get(0)).blockId());
    }

    @Test
    void replaceMatchesTheBlockAndKeepsItsTurn() {
        MacroProgram p = program(List.of(new MacroAction.PlaceBlock(0, new BlockPos(0, 0, 2), "minecraft:oak_stairs[facing=south]", Direction.UP)));
        MacroProgram r = ProgramEdits.replaceId(p, -1, "oak_stairs", "spruce_stairs");
        assertEquals("minecraft:spruce_stairs[facing=south]",
                ((MacroAction.PlaceBlock) r.segments().get(0).actions().get(0)).blockId());
        assertEquals(Map.of("minecraft:oak_stairs", 1), ProgramEdits.materials(p));
    }
}
