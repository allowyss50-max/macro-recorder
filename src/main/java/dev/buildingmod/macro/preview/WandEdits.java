package dev.buildingmod.macro.preview;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure edits the placement wand makes. Each returns a NEW program; only the chosen segment's
 * placement changes, so moving what happens before a teleport never moves what happens after it.
 */
public final class WandEdits {
    private WandEdits() {}

    public enum Nudge { FORWARD, BACK, LEFT, RIGHT, UP, DOWN }

    /** Copy of the program where segment i uses the given placement (fills defaults for the rest). */
    public static MacroProgram withPlacement(MacroProgram p, int i, Placement placement) {
        int n = p.segments().size();
        List<Placement> list = new ArrayList<>(n);
        for (int k = 0; k < n; k++) list.add(k == i ? placement : PreviewLayout.placementFor(p, k));
        return new MacroProgram(p.name(), p.raw(), p.segments(), List.copyOf(list), p.repetitions());
    }

    /** Puts the segment's origin at the given world block (where the player will start it). */
    public static MacroProgram moveTo(MacroProgram p, int i, BlockPos newOrigin) {
        return withPlacement(p, i, new Placement(newOrigin, PreviewLayout.placementFor(p, i).rotation()));
    }

    public static MacroProgram nudge(MacroProgram p, int i, int dx, int dy, int dz) {
        Placement cur = PreviewLayout.placementFor(p, i);
        return withPlacement(p, i, new Placement(cur.origin().offset(dx, dy, dz), cur.rotation()));
    }

    /** Rotates 90° around the origin; clockwise seen from above. */
    public static MacroProgram rotate(MacroProgram p, int i, boolean clockwise) {
        Placement cur = PreviewLayout.placementFor(p, i);
        Rotation r = cur.rotation().getRotated(clockwise ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90);
        return withPlacement(p, i, new Placement(cur.origin(), r));
    }

    /** Back to where it was recorded, unrotated. */
    public static MacroProgram reset(MacroProgram p, int i) {
        return withPlacement(p, i, new Placement(p.segments().get(i).recordedOrigin(), Rotation.NONE));
    }

    /** Next/previous segment index, wrapping. */
    public static int cycle(int current, int count, boolean forward) {
        if (count <= 0) return 0;
        return Math.floorMod(current + (forward ? 1 : -1), count);
    }

    /**
     * Block step {dx, dy, dz} for a nudge, relative to where the player looks (yaw in degrees,
     * Minecraft convention: 0 = south (+Z), 90 = west (-X), 180 = north, 270 = east).
     */
    public static int[] step(float yaw, Nudge n) {
        int q = Math.floorMod(Math.round(yaw / 90f), 4);
        int fx = switch (q) { case 1 -> -1; case 3 -> 1; default -> 0; };
        int fz = switch (q) { case 0 -> 1; case 2 -> -1; default -> 0; };
        // right of forward (looking down +Z, right is -X): (fx, fz) -> (-fz, fx)
        return switch (n) {
            case FORWARD -> new int[]{fx, 0, fz};
            case BACK -> new int[]{-fx, 0, -fz};
            case RIGHT -> new int[]{-fz, 0, fx};
            case LEFT -> new int[]{fz, 0, -fx};
            case UP -> new int[]{0, 1, 0};
            case DOWN -> new int[]{0, -1, 0};
        };
    }

    public static String rotationLabel(Rotation r) {
        return switch (r) {
            case NONE -> "0°";
            case CLOCKWISE_90 -> "90°";
            case CLOCKWISE_180 -> "180°";
            case COUNTERCLOCKWISE_90 -> "270°";
        };
    }
}
