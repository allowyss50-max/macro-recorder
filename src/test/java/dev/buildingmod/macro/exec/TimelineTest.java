package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TimelineTest {
    static final BlockPos O1 = new BlockPos(100, 64, 100);
    static final BlockPos O2 = new BlockPos(500, 70, -20);

    static Recording rec(int n) {
        List<Frame> f = new ArrayList<>();
        for (int i = 0; i < n; i++) f.add(new Frame(i, 0, 0, new boolean[]{i % 2 == 0}, new int[]{0}));
        return new Recording("r", 1, List.of("key.forward"), f, 100.5, 64, 100.5);
    }

    static MacroProgram program(List<Placement> pls) {
        Segment a = new Segment(0, O1, "", List.of(
                new MacroAction.MoveTo(5, new BlockPos(2, 0, 0)),
                new MacroAction.PlaceBlock(8, new BlockPos(3, 0, 0), "minecraft:stone", net.minecraft.core.Direction.UP),
                new MacroAction.GuiClick(12, "Chest", 3, 0, "PICKUP", "minecraft:stone"),
                new MacroAction.GuiClick(15, "Chest", 4, 0, "PICKUP", ""),
                new MacroAction.MoveTo(20, new BlockPos(2, 0, 0)),
                new MacroAction.Command(20, "home farm", true)));
        Segment b = new Segment(1, O2, "", List.of(
                new MacroAction.BreakBlock(40, new BlockPos(1, 0, 0), "*")));
        return new MacroProgram("t", rec(50), List.of(a, b), pls, 1);
    }

    @Test
    void framesCoverTheWholeRecordingAroundCommandsAndClicks() {
        MacroProgram p = program(List.of());
        List<Step> steps = Timeline.repetition(p, 0);
        // seg0: walk, raw[0,12), click12, raw[12,15), click15, raw[15,20), command20 | seg1: walk, raw[21,50)
        List<String> kinds = new ArrayList<>();
        for (Step s : steps) kinds.add(s.action().getClass().getSimpleName() + "@" + s.action().tick());
        assertEquals(List.of("MoveTo@0", "RawInput@0", "GuiClick@12", "RawInput@12", "GuiClick@15", "RawInput@15",
                "Command@20", "MoveTo@21", "RawInput@21"), kinds);
        assertEquals(12, ((MacroAction.RawInput) steps.get(1).action()).frames().size());
        assertEquals(29, ((MacroAction.RawInput) steps.get(8).action()).frames().size());
        assertEquals(1, steps.get(8).segment());
        int total = 0;
        for (Step s : steps) if (s.action() instanceof MacroAction.RawInput r) total += r.frames().size();
        assertEquals(49, total); // every frame except the command tick itself
        assertEquals(12f, ((MacroAction.RawInput) steps.get(3).action()).frames().get(0).yaw());
    }

    @Test
    void resumePositionOfATimelineStepIsTheFirstActionNotYetReplayed() {
        MacroProgram p = program(List.of());
        List<Step> steps = Timeline.repetition(p, 0);
        // seg0 actions: MoveTo@5, Place@8, Click@12, Click@15, MoveTo@20, Command@20 | seg1: Break@40
        assertEquals(0, Timeline.semanticIndex(p, steps.get(0))); // walk to the segment
        assertEquals(0, Timeline.semanticIndex(p, steps.get(1))); // raw[0,12): nothing done yet
        assertEquals(2, Timeline.semanticIndex(p, steps.get(2))); // click@12: walk + place are done
        assertEquals(2, Timeline.semanticIndex(p, steps.get(3))); // raw[12,15)
        assertEquals(3, Timeline.semanticIndex(p, steps.get(4))); // click@15
        assertEquals(4, Timeline.semanticIndex(p, steps.get(6))); // command@20 (MoveTo@20 comes first)
        assertEquals(1, steps.get(8).segment());
        assertEquals(0, Timeline.semanticIndex(p, steps.get(8))); // seg1 raw[21,50): the break is still to do
        // a chunk after the last action of its segment: the segment is done
        Step late = new Step(0, 1, 5, new MacroAction.RawInput(45, List.of()), steps.get(8).placement(), false);
        assertEquals(1, Timeline.semanticIndex(p, late));
    }

    @Test
    void onlyUntouchedProgramsAtTheRecordedSpotAreEligible() {
        MacroProgram p = program(List.of());
        assertTrue(Timeline.eligible(p, p.segments()));
        MacroProgram moved = program(List.of(new Placement(O1.offset(5, 0, 0), Rotation.NONE)));
        assertFalse(Timeline.eligible(moved, moved.segments()));
        MacroProgram rotated = program(List.of(new Placement(O1, Rotation.CLOCKWISE_90)));
        assertFalse(Timeline.eligible(rotated, rotated.segments()));
        List<Segment> edited = List.of(p.segments().get(0),
                new Segment(1, O2, "", List.of()));
        assertFalse(Timeline.eligible(p, edited));
        assertFalse(Timeline.eligible(new MacroProgram("s", null, p.segments(), List.of(), 1), p.segments()));
        assertFalse(Timeline.eligible(p, null));
    }

    @Test
    void idleChunksHaveNoKeys() {
        Frame blank = new Frame(0, 0, 0, new boolean[]{false}, new int[]{0});
        Frame walk = new Frame(0, 0, 0, new boolean[]{true}, new int[]{0});
        assertTrue(Timeline.idle(new MacroAction.RawInput(0, List.of(blank, blank))));
        assertFalse(Timeline.idle(new MacroAction.RawInput(0, List.of(blank, walk))));
    }

    @Test
    void creativeBreaksPlayedInSurvivalUseTheSemanticPlan() {
        List<Frame> creative = new ArrayList<>();
        List<Frame> unknown = new ArrayList<>();
        for (int t = 0; t < 10; t++) {
            creative.add(new Frame(0f, 0f, 0, new boolean[0], new int[0], null, null, Frame.CREATIVE | Frame.ON_GROUND));
            unknown.add(new Frame(0f, 0f, 0, new boolean[0], new int[0]));
        }
        MacroAction brk = new MacroAction.BreakBlock(3, new BlockPos(1, 0, 2), "minecraft:stone");
        MacroAction place = new MacroAction.PlaceBlock(2, new BlockPos(1, 0, 2), "minecraft:stone", net.minecraft.core.Direction.UP);
        Segment withBreak = new Segment(0, O1, "", List.of(place, brk));
        Segment placesOnly = new Segment(0, O1, "", List.of(place));
        Placement pl = new Placement(O1, Rotation.NONE);
        MacroProgram c = new MacroProgram("c", new Recording("c", 1, List.of(), creative, 0, 0, 0), List.of(withBreak), List.of(pl), 1);
        assertTrue(Timeline.breaksNeedSurvivalMining(c, false));
        assertFalse(Timeline.breaksNeedSurvivalMining(c, true));
        MacroProgram noBreak = new MacroProgram("p", c.raw(), List.of(placesOnly), List.of(pl), 1);
        assertFalse(Timeline.breaksNeedSurvivalMining(noBreak, false));
        MacroProgram old = new MacroProgram("o", new Recording("o", 1, List.of(), unknown, 0, 0, 0), List.of(withBreak), List.of(pl), 1);
        assertFalse(Timeline.breaksNeedSurvivalMining(old, false));
    }
}
