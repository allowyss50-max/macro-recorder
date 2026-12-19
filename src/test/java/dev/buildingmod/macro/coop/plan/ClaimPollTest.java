package dev.buildingmod.macro.coop.plan;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ClaimPollTest {
    @Test void answeredClaimIsReturnedAtOnce() {
        assertEquals(Boolean.TRUE, new ClaimPoll(CompletableFuture.completedFuture(true), "r", 0).poll(0));
        assertEquals(Boolean.FALSE, new ClaimPoll(CompletableFuture.completedFuture(false), "r", 0).poll(0));
    }

    @Test void slowLeaderNeverFreezesTheGameThread() {
        CompletableFuture<Boolean> never = new CompletableFuture<>();
        long t0 = System.nanoTime();
        ClaimPoll p = new ClaimPoll(never, "r", t0);
        long worst = 0;
        for (int tick = 0; tick < 10; tick++) {
            long s = System.nanoTime();
            assertNull(p.poll(System.nanoTime()), "no answer yet means: ask again next tick");
            worst = Math.max(worst, System.nanoTime() - s);
        }
        // the old blocking claim waited up to 250 ms per block; now a few ms at most (slack for slow CI machines)
        assertTrue(worst < TimeUnit.MILLISECONDS.toNanos(40), "poll blocked " + worst / 1_000_000 + " ms");
    }

    @Test void answerThatArrivesBetweenTicksIsPickedUp() {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        ClaimPoll p = new ClaimPoll(f, "r", System.nanoTime());
        assertNull(p.poll(System.nanoTime()));
        f.complete(true);
        assertEquals(Boolean.TRUE, p.poll(System.nanoTime()));
    }

    @Test void answerWithinTheSpinIsUsedTheSameTick() throws Exception {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        CompletableFuture.delayedExecutor(200, TimeUnit.MICROSECONDS).execute(() -> f.complete(true));
        ClaimPoll p = new ClaimPoll(f, "r", System.nanoTime());
        Boolean r = null;
        for (int i = 0; i < 50 && r == null; i++) r = p.poll(System.nanoTime());
        assertEquals(Boolean.TRUE, r);
    }

    @Test void noAnswerForTooLongCountsAsNo() {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        ClaimPoll p = new ClaimPoll(f, "r", 0);
        assertEquals(Boolean.FALSE, p.poll(ClaimPoll.GIVE_UP_NANOS + 1));
        assertTrue(f.isDone(), "the request is closed, so a late yes is handed back by the node");
        assertFalse(f.complete(true), "a late yes no longer counts");
    }

    @Test void giveUpIsNo() {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        ClaimPoll p = new ClaimPoll(f, null, 0);
        assertEquals("", p.run());
        assertTrue(p.giveUp());
        assertEquals(Boolean.FALSE, p.poll(0));
    }
}
