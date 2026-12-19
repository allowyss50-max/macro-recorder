package dev.buildingmod.macro.config;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProgramCodecTest {
    static MacroProgram sample() {
        List<String> keys = List.of("key.forward", "key.use");
        Recording raw = new Recording("tower", 1234L, keys, List.of(
                new Frame(10.5f, -3f, 2, new boolean[]{true, false}, new int[]{0, 0}),
                new Frame(11f, -2f, 3, new boolean[]{false, true}, new int[]{0, 1})), 1.5, 64, -7.25);
        List<MacroAction> a0 = List.of(
                new MacroAction.MoveTo(0, new BlockPos(1, 0, 2)),
                new MacroAction.PlaceBlock(3, new BlockPos(1, 1, 2), "minecraft:cobblestone", Direction.UP),
                new MacroAction.BreakBlock(4, new BlockPos(0, 0, 0), "*"),
                new MacroAction.UseOnBlock(5, new BlockPos(0, 1, 0), Direction.NORTH, ""),
                new MacroAction.UseItem(6, "minecraft:bread"),
                new MacroAction.Command(7, "home farm", true));
        List<MacroAction> a1 = List.of(
                new MacroAction.GuiClick(9, "Shop", 13, 0, "PICKUP", "minecraft:stone"),
                new MacroAction.RawInput(10, raw.frames()));
        List<Segment> segs = List.of(new Segment(0, new BlockPos(100, 64, -8), "minecraft:overworld", a0),
                new Segment(1, new BlockPos(5000, 70, 5000), "minecraft:overworld", a1));
        List<Placement> pls = List.of(new Placement(new BlockPos(200, 64, -8), Rotation.CLOCKWISE_90),
                new Placement(new BlockPos(5000, 70, 5000), Rotation.NONE));
        return new MacroProgram("tower", raw, segs, pls, 3);
    }

    @Test
    void roundTripKeepsEverything() {
        MacroProgram p = sample();
        MacroProgram back = ProgramCodec.decode(ProgramCodec.encode(p));
        assertEquals(p.name(), back.name());
        assertEquals(3, back.repetitions());
        assertEquals(2, back.segments().size());
        assertEquals(p.placements(), back.placements());
        Recording r = back.raw();
        assertEquals("tower", r.name());
        assertEquals(1234L, r.createdAtMillis());
        assertEquals(p.raw().keyIds(), r.keyIds());
        assertEquals(-7.25, r.startZ());
        assertEquals(2, r.frames().size());
        assertEquals(11f, r.frames().get(1).yaw());
        assertArrayEquals(new boolean[]{false, true}, r.frames().get(1).down());
        assertArrayEquals(new int[]{0, 1}, r.frames().get(1).clicks());
        assertArrayEquals(new int[]{0, 0}, r.frames().get(0).clicks());
        MacroAction.RawInput raw = (MacroAction.RawInput) back.segments().get(1).actions().get(1);
        assertArrayEquals(new int[]{0, 1}, raw.frames().get(1).clicks());
        assertEquals(3, raw.frames().get(1).hotbarSlot());
    }

    @Test
    void nonRawActionsAreEqual() {
        MacroProgram back = ProgramCodec.decode(ProgramCodec.encode(sample()));
        assertEquals(sample().segments().get(0), back.segments().get(0));
        assertEquals(sample().segments().get(1).actions().get(0), back.segments().get(1).actions().get(0));
    }

    @Test
    void missingPlacementsDefaultToRecordedOrigin() {
        MacroProgram p = sample();
        MacroProgram noPl = new MacroProgram("x", null, p.segments(), List.of(), 0);
        MacroProgram back = ProgramCodec.decode(ProgramCodec.encode(noPl));
        assertNull(back.raw());
        assertEquals(1, back.repetitions());
        assertEquals(2, back.placements().size());
        assertEquals(new Placement(new BlockPos(5000, 70, 5000), Rotation.NONE), back.placements().get(1));
    }

    @Test
    void newerFormatIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ProgramCodec.decode("{\"format\":99,\"name\":\"x\"}"));
    }

    @Test
    void fullDetailFramesRoundTripAndStayReadableByOldDecoder() {
        List<String> keys = List.of("key.forward", "key.use");
        Frame detailed = new Frame(10.5f, -3f, 2, new boolean[]{true, false}, new int[]{0, 0},
                new float[]{0.25f, 12f, -3f, 0.5f, 14.5f, -2f}, new double[]{1.23456, 64, -7.5},
                Frame.ON_GROUND | Frame.SNEAKING);
        Frame plain = new Frame(11f, -2f, 3, new boolean[]{false, true}, new int[]{0, 1});
        Recording raw = new Recording("d", 1L, keys, List.of(detailed, plain), 0, 64, 0);
        MacroProgram p = new MacroProgram("d", raw, List.of(), List.of(), 1);
        String json = ProgramCodec.encode(p);
        Recording back = ProgramCodec.decode(json).raw();
        Frame f = back.frames().get(0);
        assertArrayEquals(new float[]{0.25f, 12f, -3f, 0.5f, 14.5f, -2f}, f.look(), 1e-6f);
        assertEquals(1.2346, f.pos()[0], 1e-9);
        assertTrue(f.is(Frame.SNEAKING));
        assertFalse(back.frames().get(1).hasPos());
        assertEquals(Frame.UNKNOWN, back.frames().get(1).flags());
        // old decoder reads index 4 as the clicks array: it must be an array even when all clicks are zero
        com.google.gson.JsonArray first = com.google.gson.JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("raw").getAsJsonArray("frames").get(0).getAsJsonArray();
        assertTrue(first.get(4).isJsonArray());
        assertTrue(first.get(5).isJsonObject());
    }
}
