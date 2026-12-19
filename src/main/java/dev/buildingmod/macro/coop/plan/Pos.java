package dev.buildingmod.macro.coop.plan;

/** Plain block position so the planner needs no Minecraft classes (fast, bootstrap-free tests). */
public record Pos(int x, int y, int z) {
    public Pos below() { return new Pos(x, y - 1, z); }

    public static Pos of(int[] xyz) { return xyz == null || xyz.length < 3 ? null : new Pos(xyz[0], xyz[1], xyz[2]); }
}
