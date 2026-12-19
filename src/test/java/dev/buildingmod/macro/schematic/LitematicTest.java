package dev.buildingmod.macro.schematic;

import dev.buildingmod.macro.api.action.MacroAction.PlaceBlock;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Fixture: src/test/resources/schematic/tiny.litematic, made by make_tiny_litematic.py (see there). */
class LitematicTest {
    static Schematic tiny() throws IOException {
        try (InputStream in = LitematicTest.class.getResourceAsStream("/schematic/tiny.litematic")) {
            assertNotNull(in, "fixture missing");
            return LitematicReader.read(in, "fallback");
        }
    }

    static Schematic.Region region(Schematic s, String name) {
        return s.regions().stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void readsMetadataRegionsAndBlocks() throws IOException {
        Schematic s = tiny();
        assertEquals("Tiny hut", s.name());
        assertEquals("test", s.author());
        assertEquals(2, s.regions().size());
        Schematic.Region base = region(s, "base");
        assertEquals(List.of(0, 0, 0, 3, 3, 3), List.of(base.minX(), base.minY(), base.minZ(), base.sizeX(), base.sizeY(), base.sizeZ()));
        // 9 stone + sand, log, torch + sand, stone, stone, water (air dropped)
        assertEquals(16, base.blocks().size());
        assertTrue(base.blocks().contains(new Schematic.Block(1, 1, 1, "minecraft:oak_log", Map.of("axis", "x"))));
        assertTrue(base.blocks().contains(new Schematic.Block(1, 1, 2, "minecraft:wall_torch", Map.of("facing", "south"))));
        // entry 21 = (y2,z1,x0) spans the two longs (bits 63..65)
        assertTrue(base.blocks().contains(new Schematic.Block(0, 2, 1, "minecraft:stone", Map.of())));
        assertTrue(base.blocks().contains(new Schematic.Block(2, 2, 2, "minecraft:stone", Map.of())));
    }

    @Test
    void negativeSizeRegionUsesLowestCorner() throws IOException {
        Schematic.Region roof = region(tiny(), "roof");
        assertEquals(List.of(0, 3, 0, 3, 1, 2), List.of(roof.minX(), roof.minY(), roof.minZ(), roof.sizeX(), roof.sizeY(), roof.sizeZ()));
        assertEquals(6, roof.blocks().size());
        assertEquals("top", roof.blocks().get(0).prop("type"));
    }

    @Test
    void buildOrderOfBaseRegion() throws IOException {
        BuildOrder.Result r = BuildOrder.plan(region(tiny(), "base"));
        List<String> got = new ArrayList<>();
        for (BuildOrder.Step s : r.steps()) got.add(s.x() + "," + s.y() + "," + s.z() + " " + s.blockId().substring(10) + " " + s.face());
        assertEquals(List.of(
                // ground layer, serpentine
                "0,0,0 stone UP", "1,0,0 stone UP", "2,0,0 stone UP",
                "2,0,1 stone UP", "1,0,1 stone UP", "0,0,1 stone UP",
                "0,0,2 stone UP", "1,0,2 stone UP", "2,0,2 stone UP",
                // layer 1: solids, log by its axis, then the torch on the log
                "0,1,0 sand UP", "1,1,1 oak_log EAST", "1,1,2 wall_torch SOUTH",
                // layer 2: sand on sand, stone hanging off it (click its south face), floating stone last
                "0,2,0 sand UP", "0,2,1 stone SOUTH", "2,2,2 stone UP"), got);
        assertEquals(2, r.warnings().size(), r.warnings().toString()); // 1 water skipped, 1 floating
    }

    @Test
    void gravityBlocksWaitForSupport() {
        // sand at (1,1,0) next to stone (0,1,0); nothing under the sand: it must not hang sideways
        Schematic.Region reg = new Schematic.Region("r", 0, 0, 0, 2, 2, 1, List.of(
                new Schematic.Block(0, 0, 0, "minecraft:stone", Map.of()),
                new Schematic.Block(0, 1, 0, "minecraft:stone", Map.of()),
                new Schematic.Block(1, 1, 0, "minecraft:red_concrete_powder", Map.of())));
        BuildOrder.Result r = BuildOrder.plan(reg);
        assertEquals("minecraft:red_concrete_powder", r.steps().get(2).blockId());
        assertTrue(r.warnings().get(0).contains("nothing to stand on"));
    }

    @Test
    void skipsUpperHalvesAndBedHeads() {
        Schematic.Region reg = new Schematic.Region("r", 0, 0, 0, 1, 2, 2, List.of(
                new Schematic.Block(0, 0, 0, "minecraft:oak_door", Map.of("half", "lower", "facing", "north")),
                new Schematic.Block(0, 1, 0, "minecraft:oak_door", Map.of("half", "upper", "facing", "north")),
                new Schematic.Block(0, 0, 1, "minecraft:red_bed", Map.of("part", "head")),
                new Schematic.Block(0, 1, 1, "minecraft:oak_stairs", Map.of("half", "top"))));
        List<BuildOrder.Step> st = BuildOrder.plan(reg).steps();
        assertEquals(2, st.size());
        assertEquals("minecraft:oak_door", st.get(0).blockId());
        assertEquals("DOWN", st.get(1).face()); // upside-down stairs: click the block above
    }

    @Test
    void fixedFaces() {
        assertEquals("UP", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:stone_button", Map.of("face", "floor", "facing", "east"))));
        assertEquals("DOWN", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:lever", Map.of("face", "ceiling"))));
        assertEquals("WEST", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:oak_button", Map.of("face", "wall", "facing", "west"))));
        assertEquals("NORTH", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:ladder", Map.of("facing", "north"))));
        assertEquals("DOWN", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:lantern", Map.of("hanging", "true"))));
        assertEquals("SOUTH", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:quartz_pillar", Map.of("axis", "z"))));
        assertEquals("EAST", BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:cocoa", Map.of("facing", "west"))));
        assertNull(BuildOrder.fixedFace(new Schematic.Block(0, 0, 0, "minecraft:stone", Map.of())));
    }

    @Test
    void importerMakesOneSegmentPerRegion() throws IOException {
        MacroProgram p = new LitematicImporter().toProgram(tiny(), new BlockPos(100, 64, -50));
        assertEquals("Tiny hut", p.name());
        assertEquals(2, p.segments().size());
        Segment base = p.segments().get(0), roof = p.segments().get(1);
        assertEquals(new BlockPos(100, 64, -50), base.recordedOrigin());
        assertEquals(new BlockPos(100, 67, -50), roof.recordedOrigin());
        assertEquals(15, base.actions().size());
        assertEquals(6, roof.actions().size());
        assertEquals(new PlaceBlock(9, new BlockPos(0, 1, 0), "minecraft:sand", Direction.UP), base.actions().get(9));
        PlaceBlock firstRoof = (PlaceBlock) roof.actions().get(0);
        assertEquals(Direction.DOWN, firstRoof.face());
        assertEquals("minecraft:oak_slab[type=top]", firstRoof.blockId()); // waterlogged is not orientation
        assertEquals("minecraft:oak_log[axis=x]", ((PlaceBlock) base.actions().get(10)).blockId());
        assertEquals("minecraft:wall_torch[facing=south]", ((PlaceBlock) base.actions().get(11)).blockId());
        assertEquals(15, firstRoof.tick()); // ticks continue across segments
        assertEquals(2, p.placements().size());
        assertEquals(roof.recordedOrigin(), p.placements().get(1).origin());
        assertEquals(Rotation.NONE, p.placements().get(1).rotation());
        assertTrue(p.raw().isEmpty());
        assertEquals(1, p.repetitions());
    }

    @Test
    void orientationPropsInKnownOrder() {
        BuildOrder.Step st = new BuildOrder.Step(0, 0, 0, "minecraft:oak_door", "UP",
                Map.of("powered", "false", "hinge", "left", "half", "lower", "facing", "east", "open", "false"));
        assertEquals("minecraft:oak_door[facing=east,half=lower,hinge=left]", LitematicImporter.blockId(st));
        assertEquals("minecraft:stone", LitematicImporter.blockId(new BuildOrder.Step(0, 0, 0, "minecraft:stone", "UP", Map.of())));
    }

    @Test
    void bitPacking() {
        // 5 bits per entry, value i at index i, spanning longs
        long[] a = new long[3];
        for (int i = 0; i < 30; i++) {
            long start = (long) i * 5;
            int arr = (int) (start >> 6), bit = (int) (start & 63);
            a[arr] |= ((long) i) << bit;
            if (bit + 5 > 64) a[arr + 1] |= ((long) i) >>> (64 - bit);
        }
        for (int i = 0; i < 30; i++) assertEquals(i, LitematicReader.get(a, 5, i));
        assertEquals(2, LitematicReader.bitsFor(1));
        assertEquals(2, LitematicReader.bitsFor(4));
        assertEquals(3, LitematicReader.bitsFor(5));
        assertEquals(8, LitematicReader.bitsFor(256));
        assertEquals(9, LitematicReader.bitsFor(257));
    }

    @Test
    void rejectsNonSchematics() {
        assertThrows(IOException.class, () -> LitematicReader.read(new ByteArrayInputStream(new byte[]{1, 2, 3}), "x"));
        // valid NBT compound without Regions
        byte[] nbt = {10, 0, 0, 0};
        assertThrows(IOException.class, () -> LitematicReader.read(new ByteArrayInputStream(nbt), "x"));
    }
}
