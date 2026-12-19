package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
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
 * Shows the editor's selected actions in the world (on top of the W3 preview): green boxes for
 * placed blocks, red for broken ones, a 2-tall outline where the player walks to, each numbered
 * like in the editor list. Drawn with vanilla gizmos, same as the preview.
 */
final class EditorHighlight {
    private static final int MAX_DRAWN = 64;
    private static final int PLACE = 0xFF55FF55, PLACE_FILL = 0x4055FF55;
    private static final int BREAK = 0xFFFF5555, BREAK_FILL = 0x40FF5555;
    private static final int MOVE = 0xFFFFFFFF, USE = 0xFF55FFFF;

    private EditorHighlight() {}

    static void onEndExtraction(LevelExtractionContext ctx) {
        EditorSession s = EditorState.session;
        Minecraft mc = Minecraft.getInstance();
        if (!EditorState.highlight || s == null || !s.hasSelection() || mc.level == null) return;
        if (Services.selected == null || !Services.selected.name().equals(s.program().name())) return;
        if (s.segmentCount() == 0) return;
        Segment seg = s.program().segments().get(s.segment());
        String dim = mc.level.dimension().identifier().toString();
        if (seg.dimension() != null && !seg.dimension().isEmpty() && !seg.dimension().equals(dim)) return;
        Placement pl = ProgramEdits.placementFor(s.program(), s.segment());
        List<MacroAction> a = s.actions();
        int last = Math.min(s.selTo(), s.selFrom() + MAX_DRAWN - 1);
        try (var ignored = ctx.levelRenderer().collectPerFrameRenderThreadGizmos()) {
            for (int i = s.selFrom(); i <= last && i < a.size(); i++) draw(i, a.get(i), pl);
        }
    }

    private static void draw(int i, MacroAction a, Placement pl) {
        BlockPos rel = ProgramEdits.relOf(a);
        if (rel == null) return;
        BlockPos w = pl.toWorld(rel);
        int color;
        double h = 1;
        switch (a) {
            case MacroAction.PlaceBlock b -> {
                color = PLACE;
                Gizmos.cuboid(new AABB(w).inflate(0.03), GizmoStyle.strokeAndFill(PLACE, 2.5f, PLACE_FILL));
            }
            case MacroAction.BreakBlock b -> {
                color = BREAK;
                Gizmos.cuboid(new AABB(w).inflate(0.03), GizmoStyle.strokeAndFill(BREAK, 2.5f, BREAK_FILL));
            }
            case MacroAction.MoveTo m -> {
                color = MOVE;
                h = 2;
                Gizmos.cuboid(new AABB(w.getX() + 0.2, w.getY(), w.getZ() + 0.2, w.getX() + 0.8, w.getY() + 1.8, w.getZ() + 0.8),
                        GizmoStyle.stroke(MOVE, 2f));
            }
            default -> {
                color = USE;
                Gizmos.cuboid(new AABB(w).inflate(0.05), GizmoStyle.stroke(USE, 2.5f));
            }
        }
        Gizmos.billboardText("#" + (i + 1), new Vec3(w.getX() + 0.5, w.getY() + h + 0.3, w.getZ() + 0.5),
                TextGizmo.Style.forColorAndCentered(color)).setAlwaysOnTop();
    }
}
