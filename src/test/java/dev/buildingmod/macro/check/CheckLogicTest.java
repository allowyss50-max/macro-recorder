package dev.buildingmod.macro.check;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.v4.AreaMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CheckLogicTest {
    static long k(int x, int y, int z) {
        return AreaMath.key(x, y, z);
    }

    @Test
    void rightBlocksAreRight() {
        Map<Long, String> wanted = Map.of(k(0, 64, 0), "minecraft:stone", k(1, 64, 0), "minecraft:oak_stairs[facing=east,half=bottom]");
        Map<Long, String> world = Map.of(k(0, 64, 0), "minecraft:stone",
                k(1, 64, 0), "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]");
        CheckLogic.Outcome o = CheckLogic.compare(wanted, world::get);
        assertEquals(2, o.checked());
        assertEquals(0, o.notLoaded());
        assertTrue(o.wrong().isEmpty());
    }

    @Test
    void missingWrongAndTurned() {
        Map<Long, String> wanted = new HashMap<>();
        wanted.put(k(0, 64, 0), "minecraft:stone");
        wanted.put(k(1, 64, 0), "minecraft:oak_planks");
        wanted.put(k(2, 64, 0), "minecraft:oak_log[axis=x]");
        wanted.put(k(3, 64, 0), "minecraft:glass");
        Map<Long, String> world = new HashMap<>();
        world.put(k(0, 64, 0), "minecraft:air");
        world.put(k(1, 64, 0), "minecraft:dirt");
        world.put(k(2, 64, 0), "minecraft:oak_log[axis=y]");
        // (3,64,0) not loaded
        CheckLogic.Outcome o = CheckLogic.compare(wanted, world::get);
        assertEquals(3, o.checked());
        assertEquals(1, o.notLoaded());
        assertEquals(3, o.wrong().size());
        CheckLogic.Wrong turned = o.wrong().stream().filter(CheckLogic.Wrong::turned).findFirst().orElseThrow();
        assertEquals(k(2, 64, 0), turned.key());
        assertEquals(2, o.wrong().stream().filter(w -> !w.turned()).count());
    }

    @Test
    void slabTypeCountsButChestTypeDoesNot() {
        assertFalse(CheckLogic.propsMatch(Map.of("type", "top"), Map.of("type", "bottom")));
        assertTrue(CheckLogic.propsMatch(Map.of("type", "left", "facing", "north"), Map.of("type", "single", "facing", "north")));
        assertTrue(CheckLogic.propsMatch(Map.of("facing", "north"), Map.of()));
    }

    @Test
    void grassUnderABlockTurnsToDirtAndThatIsFine() {
        Map<Long, String> wanted = Map.of(k(0, 64, 0), "minecraft:grass_block[snowy=false]");
        Map<Long, String> world = Map.of(k(0, 64, 0), "minecraft:dirt");
        assertTrue(CheckLogic.compare(wanted, world::get).wrong().isEmpty());
        // but not the other way round
        assertEquals(1, CheckLogic.compare(Map.of(k(0, 64, 0), "minecraft:dirt"),
                Map.of(k(0, 64, 0), "minecraft:grass_block")::get).wrong().size());
    }

    @Test
    void fixesGoBottomLayerFirst() {
        Map<Long, String> wanted = new HashMap<>();
        for (int y = 66; y >= 64; y--) for (int x = 0; x < 2; x++) for (int z = 0; z < 3; z++) wanted.put(k(x, y, z), "minecraft:stone");
        CheckLogic.Outcome o = CheckLogic.compare(wanted, key -> "minecraft:air");
        assertEquals(18, o.wrong().size());
        int lastY = Integer.MIN_VALUE;
        for (CheckLogic.Wrong w : o.wrong()) {
            assertTrue(AreaMath.y(w.key()) >= lastY);
            lastY = AreaMath.y(w.key());
        }
        // serpentine: x=0 goes z up, x=1 goes z down
        List<CheckLogic.Wrong> bottom = o.wrong().subList(0, 6);
        assertEquals(0, AreaMath.z(bottom.get(0).key()));
        assertEquals(2, AreaMath.z(bottom.get(3).key()));
    }

    @Test
    void fixProgramStartsAtTheFirstWrongBlockAndBreaksTurnedBlocksFirst() {
        BlockPos origin = new BlockPos(100, 64, 100);
        Segment seg = new Segment(0, origin, "minecraft:overworld", List.of(
                new MacroAction.PlaceBlock(0, new BlockPos(1, 0, 0), "minecraft:oak_log[axis=x]", Direction.EAST),
                new MacroAction.PlaceBlock(1, new BlockPos(2, 0, 0), "minecraft:stone", Direction.UP)));
        MacroProgram p = new MacroProgram("house", null, List.of(seg), List.of(new Placement(origin, Rotation.NONE)), 1);
        List<CheckLogic.Wrong> wrong = List.of(
                new CheckLogic.Wrong(k(101, 64, 100), "minecraft:oak_log[axis=x]", "minecraft:oak_log[axis=y]", true),
                new CheckLogic.Wrong(k(102, 64, 100), "minecraft:stone", "minecraft:air", false));
        MacroProgram fix = BuildCheckerImpl.fixProgram(p, wrong);
        assertEquals("house (fixing)", fix.name());
        assertTrue(dev.buildingmod.macro.api.v4.BuildChecker.isFixProgram(fix));
        assertFalse(dev.buildingmod.macro.api.v4.BuildChecker.isFixProgram(p));
        assertEquals(1, fix.segments().size());
        BlockPos first = new BlockPos(101, 64, 100);
        assertEquals(first, fix.placements().get(0).origin());
        assertEquals(first, fix.segments().get(0).recordedOrigin());
        assertEquals("minecraft:overworld", fix.segments().get(0).dimension());
        List<MacroAction> a = fix.segments().get(0).actions();
        assertEquals(3, a.size());
        assertInstanceOf(MacroAction.BreakBlock.class, a.get(0));
        assertEquals(BlockPos.ZERO, ((MacroAction.BreakBlock) a.get(0)).rel());
        MacroAction.PlaceBlock log = (MacroAction.PlaceBlock) a.get(1);
        assertEquals(BlockPos.ZERO, log.rel());
        assertEquals(Direction.EAST, log.face());
        MacroAction.PlaceBlock stone = (MacroAction.PlaceBlock) a.get(2);
        assertEquals(new BlockPos(1, 0, 0), stone.rel());
        assertEquals(new BlockPos(102, 64, 100), fix.placements().get(0).toWorld(stone.rel()));
        assertEquals(Direction.UP, stone.face());
    }

    @Test
    void niceNames() {
        assertEquals("oak stairs", CheckLogic.nice("minecraft:oak_stairs[facing=east]"));
        assertEquals("1 2 3", CheckLogic.pos(k(1, 2, 3)));
        assertEquals("-5 -60 7", CheckLogic.pos(k(-5, -60, 7)));
    }
}
