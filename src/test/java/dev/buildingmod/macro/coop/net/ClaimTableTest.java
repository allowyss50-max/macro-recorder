package dev.buildingmod.macro.coop.net;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ClaimTableTest {
    private static final Predicate<String> ALL_ALIVE = p -> true;

    @Test
    void firstClaimWinsUntilReleased() {
        ClaimTable t = new ClaimTable();
        String k = ClaimTable.actionKey(0, 5);
        assertTrue(t.tryClaim(k, "A", ALL_ALIVE));
        assertTrue(t.tryClaim(k, "A", ALL_ALIVE), "holder may re-claim");
        assertFalse(t.tryClaim(k, "B", ALL_ALIVE));
        assertTrue(t.handledByOther(k, "B", ALL_ALIVE));
        assertFalse(t.handledByOther(k, "A", ALL_ALIVE));
        assertFalse(t.release(k, "B"), "only the holder releases");
        assertTrue(t.release(k, "A"));
        assertTrue(t.tryClaim(k, "B", ALL_ALIVE));
    }

    @Test
    void deadHolderLosesClaim() {
        ClaimTable t = new ClaimTable();
        String k = ClaimTable.actionKey(1, 1);
        t.tryClaim(k, "A", ALL_ALIVE);
        Predicate<String> aDead = p -> !p.equals("A");
        assertFalse(t.handledByOther(k, "B", aDead));
        assertNull(t.holder(k, aDead));
        assertTrue(t.tryClaim(k, "B", aDead));
    }

    @Test
    void doneIsFinal() {
        ClaimTable t = new ClaimTable();
        String k = ClaimTable.actionKey(0, 0);
        t.tryClaim(k, "A", ALL_ALIVE);
        t.markDone(k, "A");
        assertFalse(t.tryClaim(k, "A", ALL_ALIVE));
        assertFalse(t.tryClaim(k, "B", p -> false));
        assertTrue(t.handledByOther(k, "A", ALL_ALIVE), "done counts even for the doer");
        t.markClaimed(k, "C");
        assertTrue(t.isDone(k), "a late claim event can't undo done");
        assertEquals(0, t.releaseAll("A"));
    }

    @Test
    void releaseAllDropsOnlyThatMembersOpenClaims() {
        ClaimTable t = new ClaimTable();
        t.tryClaim(ClaimTable.actionKey(0, 0), "A", ALL_ALIVE);
        t.tryClaim(ClaimTable.lockKey("chest:1,2,3"), "A", ALL_ALIVE);
        t.tryClaim(ClaimTable.actionKey(0, 1), "B", ALL_ALIVE);
        assertEquals(2, t.releaseAll("A"));
        assertNull(t.holder(ClaimTable.lockKey("chest:1,2,3"), ALL_ALIVE));
        assertEquals("B", t.holder(ClaimTable.actionKey(0, 1), ALL_ALIVE));
    }

    @Test
    void newRunClearsActionsButKeepsLocks() {
        ClaimTable t = new ClaimTable();
        t.beginRun("r1");
        t.markDone(ClaimTable.actionKey(0, 0), "A");
        t.tryClaim(ClaimTable.lockKey("chest"), "A", ALL_ALIVE);
        assertFalse(t.beginRun("r1"), "same run is a no-op");
        assertTrue(t.isDone(ClaimTable.actionKey(0, 0)));
        assertTrue(t.beginRun("r2"));
        assertFalse(t.isDone(ClaimTable.actionKey(0, 0)));
        assertEquals("A", t.holder(ClaimTable.lockKey("chest"), ALL_ALIVE));
        assertEquals(Set.of("l:chest"), Set.copyOf(t.snapshot().stream().map(ClaimTable.Entry::key).toList()));
    }
}
