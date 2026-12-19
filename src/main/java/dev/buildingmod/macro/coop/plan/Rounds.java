package dev.buildingmod.macro.coop.plan;

/** Repetition rounds of a shared run: each round has its own transport run id, so done marks start fresh. */
public final class Rounds {
    private Rounds() {}

    /** Round 0 (first repetition) keeps the base id; later rounds get "#r<n>". */
    public static String runId(String base, int round) {
        return round <= 0 ? base : base + "#r" + round;
    }

    /** Accept a round message only for our program and only if it is newer than the round we are in. */
    public static boolean accept(String myBase, int myRound, String msgBase, int msgRound) {
        return myBase != null && !myBase.isEmpty() && myBase.equals(msgBase) && msgRound > myRound;
    }
}
