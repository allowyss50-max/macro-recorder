package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Place/break timing: BlockTargets (timeline aim) and BlockClicks (semantic executor). */
class BlockClicksTest {
    /** keys: forward, attack, use. attackTicks = ticks with attack held. */
    static Recording rec(int n, int... attackTicks) {
        List<Frame> f = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean atk = false;
            for (int t : attackTicks) atk |= t == i;
            f.add(new Frame(0, 30, 0, new boolean[]{false, atk, false}, new int[]{0, 0, 0}));
        }
        return new Recording("r", 1, List.of("key.forward", "key.attack", "key.use"), f, 0.5, 64, 0.5);
    }

    static CapturedEvent ev(int tick, String type, BlockPos pos, Direction face) {
        return new CapturedEvent(tick, type, pos, face, "minecraft:stone", "", -1, -1);
    }

    @Test
    void placeAimsAtTheBlockItWasPlacedAgainst() {
        BlockPos placed = new BlockPos(3, 64, 5);
        Map<Integer, BlockTargets.Target> t = BlockTargets.of(rec(20), List.of(ev(7, "PLACE", placed, Direction.UP)));
        BlockTargets.Target g = t.get(7);
        assertEquals(new BlockPos(3, 63, 5), g.block());
        assertEquals(Direction.UP, g.face());
        assertEquals(BlockTargets.Kind.PLACE, g.kind());
        assertEquals(1, t.size());
    }

    @Test
    void sidePlaceAndUse() {
        Map<Integer, BlockTargets.Target> t = BlockTargets.of(rec(20), List.of(
                ev(3, "PLACE", new BlockPos(4, 64, 0), Direction.EAST),
                ev(9, "USE_BLOCK", new BlockPos(1, 64, 1), Direction.NORTH)));
        assertEquals(new BlockPos(3, 64, 0), t.get(3).block());
        assertEquals(Direction.EAST, t.get(3).face());
        assertEquals(new BlockPos(1, 64, 1), t.get(9).block());
        assertEquals(BlockTargets.Kind.USE, t.get(9).kind());
    }

    @Test
    void heldBreakAimsEveryTickOfTheDig() {
        // attack held 4..10, block gone at 10; then held 11..14, next block gone at 14.
        Recording r = rec(30, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14);
        BlockPos a = new BlockPos(1, 64, 2), b = new BlockPos(1, 65, 2);
        Map<Integer, BlockTargets.Target> t = BlockTargets.of(r, List.of(ev(10, "BREAK", a, null), ev(14, "BREAK", b, null)));
        for (int k = 4; k <= 10; k++) assertEquals(a, t.get(k).block(), "tick " + k);
        for (int k = 11; k <= 14; k++) assertEquals(b, t.get(k).block(), "tick " + k);
        assertNull(t.get(3));
        assertNull(t.get(15));
        assertNull(t.get(10).face());
    }

    @Test
    void clickWinsOverBreakOnTheSameTick() {
        Recording r = rec(20, 5, 6);
        Map<Integer, BlockTargets.Target> t = BlockTargets.of(r, List.of(
                ev(6, "BREAK", new BlockPos(0, 64, 3), null),
                ev(6, "PLACE", new BlockPos(5, 64, 5), Direction.UP)));
        assertEquals(BlockTargets.Kind.PLACE, t.get(6).kind());
        assertEquals(BlockTargets.Kind.BREAK, t.get(5).kind());
    }

    @Test
    void noEventsNoTargets() {
        assertTrue(BlockTargets.of(rec(5), List.of()).isEmpty());
        assertTrue(BlockTargets.of(null, List.of()).isEmpty());
    }

    @Test
    void facingNeedsNoWaitWhenTheQuarterStaysTheSame() {
        assertTrue(BlockClicks.sameFacing(10, 20, -20, 30));       // both south, level
        assertTrue(BlockClicks.sameFacing(170, 0, -170, 10));      // both north (wraps)
        assertTrue(BlockClicks.sameFacing(90, 60, 100, 80));       // west, both looking down
        assertFalse(BlockClicks.sameFacing(10, 20, 100, 20));      // south -> west
        assertFalse(BlockClicks.sameFacing(10, 20, 10, 80));       // level -> looking down (pistons)
        assertFalse(BlockClicks.sameFacing(43, 0, 44, 0));         // too close to the south/west edge
        assertFalse(BlockClicks.sameFacing(0, 44, 0, 46));         // too close to 45 degrees down
        assertTrue(BlockClicks.sameFacing(720, 0, 0, 0));          // whole turns
    }

    @Test
    void clockKeepsTheRecordedSpacingAndNeverRushes() {
        BlockClicks.Clock c = new BlockClicks.Clock();
        assertFalse(c.early(100, 20));   // first click: sets the start (offset 80)
        assertTrue(c.early(101, 30));    // due at 110
        assertTrue(c.early(109, 30));
        assertFalse(c.early(110, 30));
        assertFalse(c.early(130, 35));   // 15 late (walking): go now, the rest shifts by 15
        assertTrue(c.early(131, 40));    // due 135, not 120
        assertFalse(c.early(135, 40));
        assertFalse(c.early(135, -1));   // untimed
        c.reset();
        assertFalse(c.early(500, 40));   // next repetition starts fresh
    }

    @Test
    void drillCubeIsWaitedForThenForgotten() {
        BlockClicks.AreaWait w = new BlockClicks.AreaWait();
        BlockPos c = new BlockPos(10, 64, 10);
        w.broke(c, 3, 100);
        assertTrue(w.waiting(new BlockPos(11, 65, 9), 101));
        assertFalse(w.waiting(c, 101));                          // the centre is the mined block itself
        assertFalse(w.waiting(new BlockPos(12, 64, 10), 101));   // outside 3x3x3
        assertFalse(w.waiting(new BlockPos(11, 65, 9), 100 + BlockClicks.AreaWait.WAIT + 1)); // gave up
        w.broke(c, 5, 200);
        assertTrue(w.waiting(new BlockPos(12, 62, 8), 201));
        w.done(new BlockPos(12, 62, 8));
        assertFalse(w.waiting(new BlockPos(12, 62, 8), 201));
        w.broke(c, 1, 300);
        assertFalse(w.waiting(new BlockPos(11, 64, 10), 301));   // a normal tool breaks one block
    }
}
