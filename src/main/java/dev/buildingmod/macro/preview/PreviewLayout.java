package dev.buildingmod.macro.preview;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a {@link MacroProgram} into what the preview draws, in WORLD coordinates:
 * per segment the area box, the origin, and a 2x1x1 marker (player height) for every command.
 * No rendering here, so it is unit-testable. All rel -> world math goes through
 * {@link Placement#toWorld} (the contract's single place for it).
 */
public final class PreviewLayout {
    private PreviewLayout() {}

    public enum MarkerKind {
        /** A command that moved the player (/home, /warp, /tp…): ends the segment. */
        TELEPORT_COMMAND,
        /** Any other command (/shop, /gamemode…). */
        COMMAND
    }

    /** Inclusive block bounds. */
    public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        static Bounds of(BlockPos p) {
            return new Bounds(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ());
        }

        Bounds include(BlockPos p) {
            return new Bounds(Math.min(minX, p.getX()), Math.min(minY, p.getY()), Math.min(minZ, p.getZ()),
                    Math.max(maxX, p.getX()), Math.max(maxY, p.getY()), Math.max(maxZ, p.getZ()));
        }

        public int sizeX() { return maxX - minX + 1; }
        public int sizeY() { return maxY - minY + 1; }
        public int sizeZ() { return maxZ - minZ + 1; }
    }

    /** A command marker: feet block of the player when it ran (marker is feet + head, 2 blocks tall). */
    public record Marker(MarkerKind kind, BlockPos feet, String command) {
        /** "/home base @ 120 64 -30" */
        public String label() {
            return "/" + command + " @ " + feet.getX() + " " + feet.getY() + " " + feet.getZ();
        }
    }

    public record SegmentView(int index, String dimension, BlockPos origin, Rotation rotation, Bounds area,
                              List<Marker> markers, int actionCount) {}

    /** Placement used for segment i: the program's own, or the recorded origin unrotated. */
    public static Placement placementFor(MacroProgram program, int i) {
        List<Placement> ps = program.placements();
        if (ps != null && i < ps.size() && ps.get(i) != null) return ps.get(i);
        return new Placement(program.segments().get(i).recordedOrigin(), Rotation.NONE);
    }

    public static List<SegmentView> layout(MacroProgram program) {
        List<SegmentView> out = new ArrayList<>();
        if (program == null || program.segments() == null) return out;
        for (int i = 0; i < program.segments().size(); i++) {
            out.add(layout(program.segments().get(i), placementFor(program, i)));
        }
        return out;
    }

    public static SegmentView layout(Segment segment, Placement placement) {
        BlockPos origin = placement.toWorld(BlockPos.ZERO);
        Bounds area = Bounds.of(origin);
        List<Marker> markers = new ArrayList<>();
        BlockPos standing = BlockPos.ZERO; // where the player was (rel), for commands
        List<MacroAction> actions = segment.actions() == null ? List.of() : segment.actions();
        for (MacroAction a : actions) {
            BlockPos rel = relOf(a);
            if (rel != null) area = area.include(placement.toWorld(rel));
            if (a instanceof MacroAction.MoveTo m) standing = m.rel();
            if (a instanceof MacroAction.Command c) {
                BlockPos feet = placement.toWorld(standing);
                markers.add(new Marker(c.teleports() ? MarkerKind.TELEPORT_COMMAND : MarkerKind.COMMAND,
                        feet, c.command()));
                area = area.include(feet).include(feet.above());
            }
        }
        return new SegmentView(segment.index(), segment.dimension(), origin, placement.rotation(), area,
                List.copyOf(markers), actions.size());
    }

    /** The block position an action touches, or null if it has none. */
    static BlockPos relOf(MacroAction a) {
        return switch (a) {
            case MacroAction.MoveTo m -> m.rel();
            case MacroAction.PlaceBlock p -> p.rel();
            case MacroAction.BreakBlock b -> b.rel();
            case MacroAction.UseOnBlock u -> u.rel();
            default -> null;
        };
    }
}
