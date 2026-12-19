package dev.buildingmod.macro.preview;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Draws the preview every frame with vanilla gizmos (no custom render pipeline):
 * <ul>
 *   <li>area of each segment: blue box (selected segment brighter, with a light fill)</li>
 *   <li>segment origin: white block outline + "Segment n" label</li>
 *   <li>teleport command (/home, /warp…): magenta 2x1x1 player box + "/cmd @ x y z" label</li>
 *   <li>any other command: yellow 2x1x1 player box + label</li>
 * </ul>
 * Only segments recorded in the current dimension are drawn.
 */
final class PreviewRenderer {
    static final int AREA = 0xFF3FA9F5;
    static final int AREA_SELECTED = 0xFF7FE0FF;
    static final int AREA_FILL = 0x203FA9F5;
    static final int ORIGIN = 0xFFFFFFFF;
    static final int TELEPORT_CMD = 0xFFFF55FF;
    static final int TELEPORT_FILL = 0x40FF55FF;
    static final int OTHER_CMD = 0xFFFFD23F;
    static final int OTHER_FILL = 0x40FFD23F;

    private static MacroProgram cachedFor;
    private static List<PreviewLayout.SegmentView> cached = List.of();

    private PreviewRenderer() {}

    static List<PreviewLayout.SegmentView> views(MacroProgram p) {
        if (p != cachedFor) {
            cached = PreviewLayout.layout(p);
            cachedFor = p;
        }
        return cached;
    }

    static void onEndExtraction(LevelExtractionContext ctx) {
        MacroProgram p = Services.selected;
        Minecraft mc = Minecraft.getInstance();
        if (!PreviewState.visible || p == null || mc.level == null) return;
        List<PreviewLayout.SegmentView> views = views(p);
        if (views.isEmpty()) return;
        String dim = mc.level.dimension().identifier().toString();
        int selected = PreviewState.selectedSegment(views.size());
        try (var ignored = ctx.levelRenderer().collectPerFrameRenderThreadGizmos()) {
            for (int i = 0; i < views.size(); i++) {
                PreviewLayout.SegmentView v = views.get(i);
                if (v.dimension() != null && !v.dimension().isEmpty() && !v.dimension().equals(dim)) continue;
                drawSegment(v, i, views.size(), i == selected);
            }
        }
    }

    private static void drawSegment(PreviewLayout.SegmentView v, int i, int count, boolean selected) {
        PreviewLayout.Bounds b = v.area();
        AABB area = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1);
        Gizmos.cuboid(area, selected
                ? GizmoStyle.strokeAndFill(AREA_SELECTED, 3f, AREA_FILL)
                : GizmoStyle.stroke(AREA, 1.5f));

        BlockPos o = v.origin();
        Gizmos.cuboid(o, 0.02f, GizmoStyle.stroke(ORIGIN, selected ? 3f : 1.5f));
        String head = "Segment " + (i + 1) + "/" + count
                + (v.rotation() == net.minecraft.world.level.block.Rotation.NONE ? "" : " · " + WandEdits.rotationLabel(v.rotation()))
                + (selected ? " (selected)" : "");
        label(head, new Vec3(o.getX() + 0.5, o.getY() + 1.4, o.getZ() + 0.5), selected ? AREA_SELECTED : AREA);

        for (PreviewLayout.Marker m : v.markers()) {
            boolean tp = m.kind() == PreviewLayout.MarkerKind.TELEPORT_COMMAND;
            BlockPos f = m.feet();
            AABB player = new AABB(f.getX(), f.getY(), f.getZ(), f.getX() + 1, f.getY() + 2, f.getZ() + 1);
            Gizmos.cuboid(player, tp
                    ? GizmoStyle.strokeAndFill(TELEPORT_CMD, 2.5f, TELEPORT_FILL)
                    : GizmoStyle.strokeAndFill(OTHER_CMD, 2.5f, OTHER_FILL));
            label(m.label(), new Vec3(f.getX() + 0.5, f.getY() + 2.4, f.getZ() + 0.5), tp ? TELEPORT_CMD : OTHER_CMD);
        }
    }

    private static void label(String text, Vec3 at, int color) {
        Gizmos.billboardText(text, at, TextGizmo.Style.forColorAndCentered(color)).setAlwaysOnTop();
    }
}
