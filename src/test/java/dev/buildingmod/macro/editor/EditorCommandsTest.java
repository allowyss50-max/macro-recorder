package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class EditorCommandsTest {
    private EditorSession session;
    private EditorCommands cmd;

    private void start(MacroProgram p) {
        session = new EditorSession(p);
        cmd = new EditorCommands(session, name -> name.equals("other")
                ? Optional.of(ProgramEditsTest.program(List.of(ProgramEditsTest.move(3, 3, 3)))) : Optional.empty());
    }

    private String ok(String line) {
        EditorCommands.Result r = cmd.run(line);
        assertFalse(r.error(), line + " -> " + r.message());
        return r.message();
    }

    private List<MacroAction> actions() {
        return session.actions();
    }

    @Test
    void addEditDeleteUndoRedo() {
        start(ProgramEditsTest.program(List.of(ProgramEditsTest.move(0, 0, 0))));
        ok("place cobblestone 1 0 0 up");
        assertEquals(new MacroAction.PlaceBlock(0, new BlockPos(1, 0, 0), "minecraft:cobblestone", Direction.UP), actions().get(1));
        assertEquals(1, session.selFrom());
        ok("set place stone 2 0 0");
        assertEquals("minecraft:stone", ((MacroAction.PlaceBlock) actions().get(1)).blockId());
        ok("del");
        assertEquals(1, actions().size());
        ok("undo");
        assertEquals(2, actions().size());
        ok("redo");
        assertEquals(1, actions().size());
        assertTrue(cmd.run("bogus").error());
        assertTrue(cmd.run("del").error(), "nothing selected");
    }

    @Test
    void repeatReplaceAndMaterials() {
        start(ProgramEditsTest.program(List.of(ProgramEditsTest.place(0, 0, 0, "cobblestone"))));
        ok("repeat 4 1 0 0");
        assertEquals(4, actions().size());
        assertEquals("Replaced 4 action(s)", ok("replace cobblestone stone"));
        assertEquals("No minecraft:dirt found", ok("replace dirt stone"));
        assertEquals("Per run: 4 stone", ok("materials"));
    }

    @Test
    void selectionMoveAndFind() {
        start(ProgramEditsTest.program(List.of(ProgramEditsTest.move(0, 0, 0), ProgramEditsTest.place(1, 0, 0, "stone"),
                new MacroAction.Command(0, "home base", true))));
        ok("sel 3");
        ok("up 2");
        assertInstanceOf(MacroAction.Command.class, actions().get(0));
        assertEquals(0, session.selFrom());
        assertTrue(ok("find home").startsWith("1 found"));
        ok("sel 1 2");
        ok("shift 0 5 0");
        assertEquals(new BlockPos(0, 5, 0), ProgramEdits.relOf(actions().get(1)));
    }

    @Test
    void waitsCommandsSegmentsAndSplice() {
        start(ProgramEditsTest.program(List.of(ProgramEditsTest.move(0, 0, 0), ProgramEditsTest.move(4, 0, 0))));
        ok("sel 1");
        ok("wait 2s");
        assertTrue(ActionText.isWait(actions().get(1)));
        assertEquals(40, ((MacroAction.RawInput) actions().get(1)).frames().size());
        ok("tp home");
        ok("sel 3");
        ok("split");
        assertEquals(2, session.segmentCount());
        assertEquals(1, session.segment());
        ok("splice other");
        assertEquals(3, session.segmentCount());
        assertTrue(cmd.run("splice missing").error());
        ok("seg 1");
        assertTrue(cmd.run("teardown").error(), "segment 1 places no blocks");
        ok("reps 3");
        assertEquals(3, session.program().repetitions());
        ok("saveas copy");
        assertEquals("copy", session.program().name());
        assertEquals("copy", cmd.takeSaveAs());
    }

    @Test
    void textRoundTrip() {
        List<MacroAction> all = List.of(
                ProgramEditsTest.move(1, 2, 3),
                new MacroAction.PlaceBlock(0, new BlockPos(1, 2, 3), "minecraft:oak_planks", Direction.NORTH),
                new MacroAction.BreakBlock(0, new BlockPos(1, 2, 3), "*"),
                new MacroAction.UseOnBlock(0, new BlockPos(0, 1, 0), Direction.UP, ""),
                new MacroAction.UseItem(0, "minecraft:bread"),
                new MacroAction.Command(0, "shop", false),
                new MacroAction.Command(0, "home a", true),
                new MacroAction.GuiClick(0, "Shop menu", 13, 0, "PICKUP", "minecraft:diamond"));
        for (MacroAction a : all) assertEquals(a, ActionText.parse(ActionText.format(a), 0), ActionText.format(a));
    }
}
