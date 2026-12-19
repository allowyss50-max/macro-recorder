package dev.buildingmod.macro.coop.plan;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoundsTest {
    @Test void runIdsDifferPerRound() {
        assertEquals("A-1", Rounds.runId("A-1", 0));
        assertEquals("A-1#r1", Rounds.runId("A-1", 1));
        assertNotEquals(Rounds.runId("A-1", 1), Rounds.runId("A-1", 2));
    }

    @Test void onlyNewerRoundsOfOurRunAreAccepted() {
        assertTrue(Rounds.accept("A-1", 0, "A-1", 1));
        assertFalse(Rounds.accept("A-1", 2, "A-1", 1)); // late message from an old round
        assertFalse(Rounds.accept("A-1", 2, "A-1", 2)); // duplicate
        assertFalse(Rounds.accept("A-1", 0, "B-9", 1)); // another run
        assertFalse(Rounds.accept("", 0, "A-1", 1));    // no program loaded yet
    }

    @Test void freshRoundRepartitionsEverything() {
        var jobs = PartitionerTest.floorAndWall(10, 2);
        var p = Partitioner.partition(2, jobs, java.util.List.of("A", "B"), java.util.Map.of(), java.util.Set.of());
        assertEquals(jobs.size(), p.totalJobs()); // empty done set after a new round = all work again
    }
}
