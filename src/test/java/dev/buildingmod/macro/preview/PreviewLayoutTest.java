package dev.buildingmod.macro.preview;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PreviewLayoutTest {
    private static final BlockPos ORIGIN = new BlockPos(100, 64, 200);

    private static Segment segment(int index, BlockPos origin, MacroAction... actions) {
        return new Segment(index, origin, "minecraft:overworld", List.of(actions));
    }

    @Test
    void areaCoversAllActionsAndOrigin() {
        Segment s = segment(0, ORIGIN,
                new MacroAction.MoveTo(0, new BlockPos(3, 0, 0)),
                new MacroAction.PlaceBlock(5, new BlockPos(4, 1, -2), "minecraft:cobblestone", null),
                new MacroAction.BreakBlock(9, new BlockPos(-1, -1, 5), "*"));
        var v = PreviewLayout.layout(s, new Placement(ORIGIN, Rotation.NONE));
        assertEquals(new PreviewLayout.Bounds(99, 63, 198, 104, 65, 205), v.area());
        assertEquals(ORIGIN, v.origin());
        assertTrue(v.markers().isEmpty());
    }

    @Test
    void commandMarkerSitsWherePlayerLastStoodAndIsTwoTall() {
        Segment s = segment(0, ORIGIN,
                new MacroAction.MoveTo(0, new BlockPos(2, 0, 2)),
                new MacroAction.Command(4, "shop", false),
                new MacroAction.MoveTo(8, new BlockPos(5, 0, 0)),
                new MacroAction.Command(10, "home base", true));
        var v = PreviewLayout.layout(s, new Placement(ORIGIN, Rotation.NONE));
        assertEquals(2, v.markers().size());
        var shop = v.markers().get(0);
        assertEquals(PreviewLayout.MarkerKind.COMMAND, shop.kind());
        assertEquals(new BlockPos(102, 64, 202), shop.feet());
        assertEquals("/shop @ 102 64 202", shop.label());
        var home = v.markers().get(1);
        assertEquals(PreviewLayout.MarkerKind.TELEPORT_COMMAND, home.kind());
        assertEquals(new BlockPos(105, 64, 200), home.feet());
        assertEquals(65, v.area().maxY(), "head block of the marker is inside the area");
    }

    @Test
    void commandBeforeAnyMoveIsAtOrigin() {
        Segment s = segment(0, ORIGIN, new MacroAction.Command(0, "home", true));
        var v = PreviewLayout.layout(s, new Placement(new BlockPos(0, 70, 0), Rotation.NONE));
        assertEquals(new BlockPos(0, 70, 0), v.markers().get(0).feet());
    }

    @Test
    void placementMovesAndRotates() {
        Segment s = segment(0, ORIGIN, new MacroAction.PlaceBlock(0, new BlockPos(3, 0, 0), "minecraft:stone", null));
        var v = PreviewLayout.layout(s, new Placement(new BlockPos(0, 64, 0), Rotation.CLOCKWISE_90));
        // (3,0,0) rotated clockwise -> (0,0,3)
        assertEquals(new PreviewLayout.Bounds(0, 64, 0, 0, 64, 3), v.area());
    }

    @Test
    void missingPlacementsDefaultToRecordedOrigin() {
        MacroProgram p = new MacroProgram("x", null,
                List.of(segment(0, ORIGIN), segment(1, new BlockPos(0, 80, 0))), null, 1);
        var views = PreviewLayout.layout(p);
        assertEquals(2, views.size());
        assertEquals(new BlockPos(0, 80, 0), views.get(1).origin());
        assertEquals(Rotation.NONE, views.get(1).rotation());
        assertTrue(PreviewLayout.layout(null).isEmpty());
    }
}
