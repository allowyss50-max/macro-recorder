package dev.buildingmod.macro.coop.plan;

/**
 * One block action that can be shared between co-op members. World coordinates (placement already applied).
 * against = the block a placement is clicked on (null when unknown / not a placement).
 */
public record Job(int seg, int idx, Kind kind, Pos pos, Pos against, String itemId) {
    public enum Kind { PLACE, BREAK, USE }

    public String claimKey() { return "a:" + seg + ":" + idx; }

    /** Program order: segment first, then index. */
    public long order() { return ((long) seg << 32) | (idx & 0xffffffffL); }
}
