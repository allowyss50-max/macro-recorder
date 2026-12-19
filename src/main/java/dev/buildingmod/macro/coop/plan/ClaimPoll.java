package dev.buildingmod.macro.coop.plan;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One claim request waiting for the leader's answer, polled from the game thread without blocking it.
 *
 * <p>Before, every shared block made the game thread wait for the leader's answer (up to 250 ms) before it could
 * continue: harmless with one fast leader, but with three windows on one Mac a busy leader made every member's
 * window hitch once per block. Now the game thread waits at most {@link #SPIN_NANOS} (the answer from a window on
 * the same computer is normally there well within that); otherwise the run goes on and asks again next tick.
 * After {@link #GIVE_UP_NANOS} without an answer it counts as "not yours" (a late "yes" is handed back by the node).
 */
final class ClaimPoll {
    static final long SPIN_NANOS = TimeUnit.MILLISECONDS.toNanos(3);
    static final long GIVE_UP_NANOS = TimeUnit.SECONDS.toNanos(1);

    private final CompletableFuture<Boolean> answer;
    private final String run;
    private final long sentAt;

    ClaimPoll(CompletableFuture<Boolean> answer, String run, long sentAt) {
        this.answer = answer;
        this.run = run == null ? "" : run;
        this.sentAt = sentAt;
    }

    String run() {
        return run;
    }

    /** TRUE/FALSE once answered; null while still waiting (never blocks longer than SPIN_NANOS). */
    Boolean poll(long now) {
        if (answer.isDone()) return result();
        try {
            return answer.get(SPIN_NANOS, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            // not yet
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException e) {
            return false;
        }
        if (now - sentAt > GIVE_UP_NANOS) {
            giveUp();
            return result();   // false, or a "yes" that arrived just now
        }
        return null;
    }

    /** Stop waiting: counts as "no". True (for removeIf). */
    boolean giveUp() {
        answer.complete(false);
        return true;
    }

    private Boolean result() {
        try {
            return answer.getNow(false);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
