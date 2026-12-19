package dev.buildingmod.macro.exec;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure rules (unit-tested) for placing a block so its state comes out like the recording/schematic:
 * facing, axis and half/type from {@code BlockIds.props}, after the segment's Placement rotation.
 *
 * How vanilla decides, which these rules copy:
 * - axis (logs, pillars, chains): the axis of the clicked face -> click a face along that axis.
 * - half=top / type=top (stairs, slabs, trapdoors): click the underside of the block above, or the
 *   upper half of a side face; bottom = the top of the block below or the lower half of a side.
 * - facing: stairs, doors, fence gates and beds face where the player looks; most others (furnace,
 *   chest, repeater, piston...) face the player, i.e. the opposite. Vertical facing = look down/up.
 */
public final class PlaceAim {
    private PlaceAim() {}

    /** facing/axis props rotated by the placement rotation (other props unchanged). */
    public static Map<String, String> rotate(Map<String, String> props, Rotation r) {
        Map<String, String> out = new LinkedHashMap<>(props);
        Direction f = direction(props.get("facing"));
        if (f != null && f.getAxis().isHorizontal()) out.put("facing", name(r.rotate(f)));
        String axis = props.get("axis");
        if (("x".equals(axis) || "z".equals(axis)) && (r == Rotation.CLOCKWISE_90 || r == Rotation.COUNTERCLOCKWISE_90)) {
            out.put("axis", "x".equals(axis) ? "z" : "x");
        }
        return out;
    }

    /** Clicked faces to try, best first: matching the axis or half, then the recorded face, then the rest. */
    public static List<Direction> faceOrder(Direction recorded, Map<String, String> props) {
        List<Direction> order = new ArrayList<>();
        String axis = props.get("axis");
        if (axis != null) {
            for (Direction d : Direction.values()) {
                if (d.getAxis().getName().equals(axis)) add(order, d);
            }
        }
        Boolean top = wantsTop(props);
        if (top != null) add(order, top ? Direction.DOWN : Direction.UP);
        if (recorded != null) add(order, recorded);
        for (Direction d : Direction.values()) {
            if (top != null && d.getAxis() == Direction.Axis.Y) continue; // wrong half
            add(order, d);
        }
        return order;
    }

    /** true = top half, false = bottom half, null = no half/type prop. */
    public static Boolean wantsTop(Map<String, String> props) {
        String h = props.containsKey("half") ? props.get("half") : props.get("type");
        if ("top".equals(h) || "upper".equals(h)) return true;
        if ("bottom".equals(h) || "lower".equals(h)) return false;
        return null;
    }

    /** Height offset of the hit point on a horizontal (side) face: +0.25 top half, -0.25 bottom half. */
    public static double sideHitYOffset(Map<String, String> props) {
        Boolean top = wantsTop(props);
        return top == null ? 0 : top ? 0.25 : -0.25;
    }

    /** True for blocks that face the same way as the player looks (else they face the player). */
    public static boolean facesLikePlayer(String baseId) {
        return baseId.endsWith("_stairs") || baseId.endsWith("_door") || baseId.endsWith("_fence_gate")
                || baseId.endsWith("_bed");
    }

    /**
     * Player rotation for the facing prop: {yaw, pitch}, or null when there is no facing to aim for.
     * pitch is null when only the yaw matters (keep looking at the hit point, but within ±40°).
     */
    public static float[] aim(String baseId, Map<String, String> props) {
        Direction f = direction(props.get("facing"));
        if (f == null) return null;
        boolean same = facesLikePlayer(baseId);
        Direction look = same ? f : f.getOpposite();
        if (look == Direction.UP) return new float[]{Float.NaN, -89f};
        if (look == Direction.DOWN) return new float[]{Float.NaN, 89f};
        return new float[]{yawOf(look), Float.NaN};
    }

    /** Yaw that makes the player face d (south 0, west 90, north 180, east -90). */
    public static float yawOf(Direction d) {
        return switch (d) {
            case SOUTH -> 0f;
            case WEST -> 90f;
            case NORTH -> 180f;
            case EAST -> -90f;
            default -> 0f;
        };
    }

    static Direction direction(String name) {
        if (name == null) return null;
        for (Direction d : Direction.values()) if (name(d).equals(name)) return d;
        return null;
    }

    static String name(Direction d) {
        return d.name().toLowerCase(Locale.ROOT);
    }

    private static void add(List<Direction> list, Direction d) {
        if (!list.contains(d)) list.add(d);
    }
}
