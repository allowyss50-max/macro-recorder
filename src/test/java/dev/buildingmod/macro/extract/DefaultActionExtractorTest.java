package dev.buildingmod.macro.extract;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroAction.*;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DefaultActionExtractorTest {
    static final List<String> KEYS = List.of("key.forward", "key.attack", "key.drop", "key.swapOffhand");
    final DefaultActionExtractor ex = new DefaultActionExtractor();

    static Recording raw(int ticks, double x, double y, double z) {
        List<Frame> f = new ArrayList<>();
        for (int i = 0; i < ticks; i++) f.add(new Frame(0, 0, 0, new boolean[KEYS.size()], new int[KEYS.size()]));
        return new Recording("r", 42, KEYS, f, x, y, z);
    }

    static CapturedEvent ev(int tick, String type, BlockPos pos, Direction face, String id, String text) {
        return new CapturedEvent(tick, type, pos, face, id, text, -1, -1);
    }

    static BlockPos p(int x, int y, int z) { return new BlockPos(x, y, z); }

    @Test
    void noEventsGivesOneEmptySegmentAtStart() {
        List<Segment> s = ex.extract(raw(5, 10.7, 64.0, -3.2), List.of());
        assertEquals(1, s.size());
        assertEquals(p(10, 64, -4), s.get(0).recordedOrigin());
        assertTrue(s.get(0).actions().isEmpty());
        assertEquals(0, s.get(0).index());
    }

    @Test
    void placeBreakUseAreRelativeToStart() {
        List<CapturedEvent> e = List.of(
                ev(0, EventTypes.POSITION, p(100, 64, 100), null, "", "minecraft:overworld"),
                ev(3, EventTypes.PLACE, p(101, 64, 102), Direction.UP, "minecraft:cobblestone", ""),
                ev(4, EventTypes.BREAK, p(99, 65, 100), null, "minecraft:dirt", ""),
                ev(5, EventTypes.BREAK, p(99, 66, 100), null, "", ""),
                ev(6, EventTypes.USE_BLOCK, p(100, 64, 98), Direction.SOUTH, "", ""),
                ev(7, EventTypes.USE_ITEM, null, null, "minecraft:bread", ""));
        Segment s = ex.extract(raw(10, 100.5, 64, 100.5), e).get(0);
        assertEquals("minecraft:overworld", s.dimension());
        assertEquals(List.of(
                new PlaceBlock(3, p(1, 0, 2), "minecraft:cobblestone", Direction.UP),
                new BreakBlock(4, p(-1, 1, 0), "minecraft:dirt"),
                new BreakBlock(5, p(-1, 2, 0), "*"),
                new UseOnBlock(6, p(0, 0, -2), Direction.SOUTH, ""),
                new UseItem(7, "minecraft:bread")), s.actions());
    }

    @Test
    void positionsBecomeDedupedMoveTo() {
        List<CapturedEvent> e = List.of(
                ev(0, EventTypes.POSITION, p(0, 64, 0), null, "", "d"),
                ev(10, EventTypes.POSITION, p(2, 64, 0), null, "", "d"),
                ev(20, EventTypes.POSITION, p(2, 64, 0), null, "", "d"),
                ev(30, EventTypes.POSITION, p(4, 65, 1), null, "", "d"));
        List<MacroAction> a = ex.extract(raw(40, 0, 64, 0), e).get(0).actions();
        assertEquals(List.of(new MoveTo(10, p(2, 0, 0)), new MoveTo(30, p(4, 1, 1))), a);
    }

    @Test
    void teleportSplitsSegmentsAndCommandIsMarked() {
        List<CapturedEvent> e = List.of(
                ev(0, EventTypes.POSITION, p(0, 64, 0), null, "", "minecraft:overworld"),
                ev(5, EventTypes.PLACE, p(1, 64, 0), Direction.UP, "minecraft:stone", ""),
                ev(10, EventTypes.COMMAND, null, null, "", "home chest"),
                ev(25, EventTypes.TELEPORT, p(500, 70, -200), null, "", "minecraft:the_nether"),
                ev(30, EventTypes.PLACE, p(501, 70, -200), Direction.UP, "minecraft:stone", ""),
                ev(40, EventTypes.COMMAND, null, null, "", "/say hi"));
        List<Segment> s = ex.extract(raw(50, 0, 64, 0), e);
        assertEquals(2, s.size());
        assertEquals(p(0, 64, 0), s.get(0).recordedOrigin());
        assertEquals("minecraft:overworld", s.get(0).dimension());
        assertEquals(List.of(
                new PlaceBlock(5, p(1, 0, 0), "minecraft:stone", Direction.UP),
                new MoveTo(10, p(0, 0, 0)),
                new Command(10, "home chest", true)), s.get(0).actions());
        assertEquals(1, s.get(1).index());
        assertEquals(p(500, 70, -200), s.get(1).recordedOrigin());
        assertEquals("minecraft:the_nether", s.get(1).dimension());
        assertEquals(List.of(
                new PlaceBlock(30, p(1, 0, 0), "minecraft:stone", Direction.UP),
                new MoveTo(40, p(0, 0, 0)),
                new Command(40, "say hi", false)), s.get(1).actions());
    }

    @Test
    void teleportTooLateOrAfterAnotherCommandDoesNotCount() {
        List<CapturedEvent> late = List.of(
                ev(0, EventTypes.COMMAND, null, null, "", "spawn"),
                ev(DefaultActionExtractor.TELEPORT_WINDOW_TICKS + 1, EventTypes.TELEPORT, p(9, 9, 9), null, "", ""));
        assertFalse(((Command) ex.extract(raw(100, 0, 0, 0), late).get(0).actions().get(1)).teleports());
        List<CapturedEvent> other = List.of(
                ev(0, EventTypes.COMMAND, null, null, "", "a"),
                ev(2, EventTypes.COMMAND, null, null, "", "b"),
                ev(4, EventTypes.TELEPORT, p(9, 9, 9), null, "", ""));
        List<MacroAction> a = ex.extract(raw(10, 0, 0, 0), other).get(0).actions();
        assertFalse(((Command) a.get(1)).teleports());
        assertTrue(((Command) a.get(3)).teleports());
    }

    @Test
    void everyCommandIsPrecededByMoveToFeet() {
        List<CapturedEvent> e = List.of(
                ev(0, EventTypes.POSITION, p(0, 64, 0), null, "", "d"),
                ev(10, EventTypes.POSITION, p(3, 64, 1), null, "", "d"),
                ev(11, EventTypes.COMMAND, null, null, "", "a"),
                ev(12, EventTypes.COMMAND, null, null, "", "b"));
        assertEquals(List.of(
                new MoveTo(10, p(3, 0, 1)),
                new MoveTo(11, p(3, 0, 1)), new Command(11, "a", false),
                new MoveTo(12, p(3, 0, 1)), new Command(12, "b", false)),
                ex.extract(raw(20, 0, 64, 0), e).get(0).actions());
    }

    @Test
    void guiClicks() {
        CapturedEvent c = new CapturedEvent(3, EventTypes.GUI_CLICK, null, null, "minecraft:diamond",
                EventTypes.guiText("QUICK_MOVE", "Shop - Blocks"), 13, 0);
        assertEquals(List.of(new GuiClick(3, "Shop - Blocks", 13, 0, "QUICK_MOVE", "minecraft:diamond")),
                ex.extract(raw(5, 0, 0, 0), List.of(c)).get(0).actions());
    }

    @Test
    void dropAndSwapBecomeMergedRawInput() {
        Recording r = raw(10, 0, 0, 0);
        List<Frame> f = new ArrayList<>(r.frames());
        f.set(2, new Frame(1, 2, 3, new boolean[4], new int[]{0, 0, 1, 0}));
        f.set(3, new Frame(1, 2, 3, new boolean[4], new int[]{0, 0, 0, 1}));
        f.set(7, new Frame(1, 2, 3, new boolean[4], new int[]{0, 0, 2, 0}));
        f.set(8, new Frame(1, 2, 3, new boolean[4], new int[]{0, 1, 0, 0})); // attack: not raw
        r = new Recording("r", 1, KEYS, f, 0, 0, 0);
        List<MacroAction> a = ex.extract(r, List.of(ev(5, EventTypes.USE_ITEM, null, null, "minecraft:egg", ""))).get(0).actions();
        assertEquals(3, a.size());
        assertEquals(2, a.get(0).tick());
        assertEquals(2, ((RawInput) a.get(0)).frames().size());
        assertEquals(5, a.get(1).tick());
        assertEquals(7, a.get(2).tick());
        assertEquals(1, ((RawInput) a.get(2)).frames().size());
    }

    @Test
    void eventsOutOfOrderAreSorted() {
        List<CapturedEvent> e = List.of(
                ev(9, EventTypes.USE_ITEM, null, null, "b", ""),
                ev(2, EventTypes.USE_ITEM, null, null, "a", ""));
        List<MacroAction> a = ex.extract(raw(10, 0, 0, 0), e).get(0).actions();
        assertEquals("a", ((UseItem) a.get(0)).itemId());
    }

    @Test
    void unknownTypesAreIgnored() {
        assertTrue(ex.extract(raw(1, 0, 0, 0), List.of(ev(0, "FUTURE", null, null, "", ""))).get(0).actions().isEmpty());
    }

    @Test
    void programForUsesEventsAndDefaultPlacements() {
        Settings.repetitions = 3;
        Recording r = raw(30, 0, 64, 0);
        DefaultActionExtractor withEvents = new DefaultActionExtractor(rec -> List.of(
                ev(1, EventTypes.COMMAND, null, null, "", "home"),
                ev(2, EventTypes.TELEPORT, p(50, 64, 50), null, "", "")), m -> {});
        MacroProgram prog = withEvents.programFor(r);
        assertEquals("r", prog.name());
        assertSame(r, prog.raw());
        assertEquals(2, prog.segments().size());
        assertEquals(2, prog.placements().size());
        assertEquals(p(50, 64, 50), prog.placements().get(1).origin());
        assertEquals(Rotation.NONE, prog.placements().get(1).rotation());
        assertEquals(3, prog.repetitions());
        Settings.repetitions = 1;
    }

    @Test
    void programForSurvivesBrokenEventSource() {
        List<String> warnings = new ArrayList<>();
        DefaultActionExtractor broken = new DefaultActionExtractor(rec -> { throw new IOException("boom"); }, warnings::add);
        MacroProgram prog = broken.programFor(raw(3, 0, 0, 0));
        assertEquals(1, prog.segments().size());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("boom"));
    }

    @Test
    void guiTextHelpers() {
        assertEquals("PICKUP", EventTypes.guiClickType(EventTypes.guiText("PICKUP", "Chest")));
        assertEquals("Large Chest", EventTypes.guiTitle(EventTypes.guiText("SWAP", "Large Chest")));
        assertEquals("", EventTypes.guiTitle(EventTypes.guiText("SWAP", "")));
    }

    @Test
    void placeKeepsTheRecordedTurn() {
        assertEquals("minecraft:oak_stairs[facing=south,half=bottom]", DefaultActionExtractor.placedId(
                ev(3, EventTypes.PLACE, new BlockPos(1, 64, 2), Direction.UP, "minecraft:oak_stairs", "[facing=south,half=bottom]")));
        assertEquals("minecraft:stone", DefaultActionExtractor.placedId(
                ev(3, EventTypes.PLACE, new BlockPos(1, 64, 2), Direction.UP, "minecraft:stone", "")));
        assertEquals("minecraft:stone", DefaultActionExtractor.placedId(
                ev(3, EventTypes.PLACE, new BlockPos(1, 64, 2), Direction.UP, "minecraft:stone", null)));
    }
}
