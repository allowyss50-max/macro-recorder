package dev.buildingmod.macro.part;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PartFilterTest {
    static final BlockPos O = new BlockPos(100, 64, 200);

    /** A 3 wide (x), 4 high, 2 long (z) solid box, plus a walk and a command. */
    static MacroProgram box(Rotation r) {
        List<MacroAction> a = new ArrayList<>();
        a.add(new MacroAction.MoveTo(0, new BlockPos(-1, 0, 0)));
        for (int y = 0; y < 4; y++)
            for (int x = 0; x < 3; x++)
                for (int z = 0; z < 2; z++) a.add(new MacroAction.PlaceBlock(0, new BlockPos(x, y, z), "minecraft:stone", Direction.UP));
        a.add(new MacroAction.Command(0, "home", false));
        Segment s = new Segment(0, O, "", List.copyOf(a));
        return new MacroProgram("tower", null, List.of(s), List.of(new Placement(O, r)), 1);
    }

    @Test
    void boxAndCount() {
        List<BlockPos> placed = PartFilter.placed(box(Rotation.NONE));
        assertEquals(24, placed.size());
        PartFilter.Box b = PartFilter.boxOf(placed);
        assertEquals(new PartFilter.Box(100, 64, 200, 102, 67, 201), b);
        assertEquals(3, b.sizeX());
        assertEquals(4, b.sizeY());
        assertEquals(2, b.sizeZ());
        assertEquals(6, PartFilter.count(placed, new PartFilter.Box(100, 64, 200, 102, 64, 201)));
    }

    @Test
    void bottomTwoLayersKeepOtherSteps() {
        MacroProgram p = box(Rotation.NONE);
        PartFilter.Box whole = PartFilter.boxOf(PartFilter.placed(p));
        PartFilter.Box part = new PartFilter.Box(100, 64, 200, 102, 65, 201);
        MacroProgram cut = PartFilter.filter(p, part, PartFilter.suffix(whole, part));
        assertEquals("tower (layers 1-2)", cut.name());
        List<MacroAction> a = cut.segments().get(0).actions();
        assertEquals(12 + 2, a.size());
        assertInstanceOf(MacroAction.MoveTo.class, a.get(0));
        assertInstanceOf(MacroAction.Command.class, a.get(a.size() - 1));
        assertEquals(p.placements(), cut.placements());
    }

    @Test
    void worksInWorldPositionsAfterRotation() {
        MacroProgram p = box(Rotation.CLOCKWISE_90);
        List<BlockPos> placed = PartFilter.placed(p);
        PartFilter.Box whole = PartFilter.boxOf(placed);
        // rotated 90°: 3 wide in x becomes 3 long in z
        assertEquals(2, whole.sizeX());
        assertEquals(3, whole.sizeZ());
        PartFilter.Box oneColumn = new PartFilter.Box(whole.minX(), whole.minY(), whole.minZ(), whole.minX(), whole.maxY(), whole.maxZ());
        MacroProgram cut = PartFilter.filter(p, oneColumn, PartFilter.suffix(whole, oneColumn));
        assertEquals("tower (part)", cut.name());
        assertEquals(12, PartFilter.placed(cut).size());
        for (BlockPos b : PartFilter.placed(cut)) assertEquals(whole.minX(), b.getX());
    }

    @Test
    void suffixes() {
        PartFilter.Box whole = new PartFilter.Box(0, 10, 0, 4, 19, 4);
        assertEquals(" (layer 3)", PartFilter.suffix(whole, new PartFilter.Box(0, 12, 0, 4, 12, 4)));
        assertEquals("", PartFilter.suffix(whole, whole));
        assertEquals(" (layers 1-5) (part)", PartFilter.suffix(whole, new PartFilter.Box(1, 10, 0, 4, 14, 4)));
    }

    @Test
    void emptyProgramHasNoBox() {
        assertNull(PartFilter.boxOf(List.of()));
        assertTrue(PartFilter.placed(null).isEmpty());
    }
}
