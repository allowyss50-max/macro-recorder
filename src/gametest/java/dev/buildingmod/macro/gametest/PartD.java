package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.homes.HomesInit;
import dev.buildingmod.macro.preview.PreviewLayout;
import dev.buildingmod.macro.ui.Ui;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** TEST_GUIDE part D (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartD extends TestWorld {
    @Override
    void run() {
        Checks.check("D1", "Edit opens the editor with the steps", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            c.waitTicks(3);
            Kit.click(c, "✎ Edit");
            Checks.expect(Kit.screenName(c).equals("EditorScreen"), "opened " + Kit.screenName(c));
            c.takeScreenshot("feature-d1-editor");
        });
        Checks.check("D2", "click a step, Shift-click another: both and everything between are selected", () -> {
            Checks.expect(Kit.screenName(c).equals("EditorScreen"), "editor not open");
            clickRow(1, false);
            clickRow(3, true);
            String sel = selectedRows();
            Checks.expect(sel.equals("1,2,3"), "selected rows: [" + sel + "]; editor says: " + editorMessage());
        });
        Checks.check("D3a", "each tool changes the steps and Undo takes it back", () -> {
            StringBuilder bad = new StringBuilder();
            String[][] tools = {{"✖ Delete", "2-3"}, {"▲ Move up", "2-3"}, {"▼ Move down", "2-3"}, {"Copy", "2-3"},
                    {"⌛ Wait 1 s", "2-3"}, {"Mirror X", "all"}, {"Turn 90°", "all"}};
            for (String[] t : tools) {
                if (t[1].equals("all")) {
                    Kit.type(c, 0, "all");
                    clickTool("▶ Run");
                } else {
                    clickRow(2, false);
                    clickRow(3, true);
                }
                MacroProgram before = c.computeOnClient(mc -> Services.selected);
                clickTool(t[0]);
                MacroProgram after = c.computeOnClient(mc -> Services.selected);
                if (before.equals(after)) bad.append(t[0]).append(": nothing changed (").append(editorMessage()).append("); ");
                clickTool("Undo");
                MacroProgram undone = c.computeOnClient(mc -> Services.selected);
                if (!before.equals(undone)) bad.append(t[0]).append(": Undo did not restore it (").append(editorMessage()).append("); ");
            }
            Checks.expect(bad.isEmpty(), bad.toString());
        });
        Checks.check("D6", "Highlight shows the selected steps in the world (and says if it is on or off)", () -> {
            Kit.type(c, 0, "all");
            clickTool("▶ Run");
            boolean was = highlightOn();
            clickTool("Highlight");
            boolean now = highlightOn();
            Checks.expect(was != now, "Highlight button did nothing");
            if (!now) clickTool("Highlight");
            Checks.expect(highlightOn(), "could not turn the highlight on");
            Checks.expect(editorMessage().toLowerCase().contains("on"), "message after turning it on: " + editorMessage());
            c.takeScreenshot("feature-d6-highlight");
        });
        Checks.check("D4", "replace stone cobblestone", () -> {
            Kit.type(c, 0, "replace stone cobblestone");
            Kit.click(c, "▶ Run");
            MacroProgram p = c.computeOnClient(mc -> Services.selected);
            int cobble = Kit.count(p, a -> a instanceof MacroAction.PlaceBlock pb && pb.blockId().contains("cobblestone"));
            Checks.expect(cobble >= 3, "cobblestone placements after replace: " + cobble);
            Checks.expect(editorMessage().matches("Replaced \\d+ action.*"), "message after replace: " + editorMessage());
        });
        Checks.check("D3", "Undo takes it back", () -> {
            clickTool("Undo");
            MacroProgram p = c.computeOnClient(mc -> Services.selected);
            int cobble = Kit.count(p, a -> a instanceof MacroAction.PlaceBlock pb && pb.blockId().contains("cobblestone"));
            Checks.expect(cobble == 0, "still " + cobble + " cobblestone after undo");
        });
        Checks.check("D5", "repeat 3 0 1 0 triples the selection", () -> {
            MacroProgram before = c.computeOnClient(mc -> Services.selected);
            int n0 = Kit.count(before, a -> a instanceof MacroAction.PlaceBlock);
            clickRow(1, false); // select the first step
            Kit.type(c, 0, "all");
            Kit.click(c, "▶ Run");
            Kit.type(c, 0, "repeat 3 0 1 0");
            Kit.click(c, "▶ Run");
            MacroProgram p = c.computeOnClient(mc -> Services.selected);
            int n = Kit.count(p, a -> a instanceof MacroAction.PlaceBlock);
            Checks.expect(n == n0 * 3, "placements " + n0 + " -> " + n);
            clickTool("Undo");
        });
        Checks.check("D7", "help lists the commands", () -> {
            Kit.type(c, 0, "help");
            Kit.click(c, "▶ Run");
            c.takeScreenshot("feature-d7-help");
            String help = editorMessage();
            Checks.expect(help.contains("repeat") && help.contains("replace") && help.contains("mirror"),
                    "help does not list the commands: " + help);
        });
        Checks.check("D8", "U with nothing selected says what to do", () -> {
            Kit.closeScreen(c);
            MacroProgram keep = c.computeOnClient(mc -> Services.selected);
            c.runOnClient(mc -> Services.selected = null);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_E);
            Screen s = Kit.screen(c);
            boolean says = Kit.told(c, "select") || Kit.told(c, "record");
            c.takeScreenshot("feature-d8-editor-empty");
            Kit.closeScreen(c);
            c.runOnClient(mc -> Services.selected = keep);
            Checks.expect(says || (s != null && s.getClass().getSimpleName().equals("EditorScreen")),
                    "no message and no editor: " + Kit.messages(c));
        });
        Checks.check("D5b", "repeat 3 0 1 0, then play it: builds it 3 times, each 1 block higher", () -> {
            MacroProgram keep = c.computeOnClient(mc -> Services.selected);
            Checks.expect(keep != null, "nothing selected");
            try {
                c.setScreen(() -> new dev.buildingmod.macro.editor.EditorScreen(null));
                c.waitTicks(3);
                Kit.type(c, 0, "all");
                Kit.click(c, "▶ Run");
                Kit.type(c, 0, "repeat 3 0 1 0");
                Kit.click(c, "▶ Run");
                Checks.expect(editorMessage().startsWith("Now happens 3 times"), "repeat says: " + editorMessage());
                Kit.closeScreen(c);
                clearArea();
                goHome();
                Kit.clearMessages(c);
                Kit.combo(c, InputConstants.KEY_S);
                Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start: " + Kit.messages(c));
                Checks.expect(Kit.waitUntil(c, 20 * 60, () -> !Kit.running()), "still running after 60 s");
                c.takeScreenshot("feature-d5-repeat-built");
                for (int up = 0; up < 3; up++) checkBuilt(new BlockPos(0, up, 0), " (copy " + (up + 1) + ", " + up + " higher)");
            } finally {
                c.runOnClient(mc -> {
                    try {
                        Services.library.save(keep);
                    } catch (Exception ignored) {
                    }
                    Services.selected = keep;
                });
                clearArea();
                goHome();
            }
        });
    }

    /** Clicks list row n (1-based), with Shift held when extend. Scrolls the list if needed. */
    private static void clickRow(int n, boolean extend) {
        if (extend) c.getInput().holdShift();
        try {
            String plain = "   " + n + ".", sel = "» " + n + ".";
            if (Kit.hasButton(c, sel)) Kit.click(c, sel);
            else Kit.click(c, plain);
        } finally {
            if (extend) c.getInput().releaseShift();
        }
    }

    /** Row numbers shown as selected ("» n."). */
    private static String selectedRows() {
        return c.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (var w : Kit.widgets(mc.gui.screen())) {
                String t = w.getMessage().getString();
                if (t.startsWith("» ")) {
                    String num = t.substring(2, t.indexOf('.'));
                    sb.append(sb.isEmpty() ? "" : ",").append(num);
                }
            }
            return sb.toString();
        });
    }

    /** Clicks a tool button, turning the tool pages ("More ▶") until it shows. */
    private static void clickTool(String label) {
        for (int i = 0; i < 4 && !Kit.hasButton(c, label); i++) {
            if (!Kit.hasButton(c, "More ▶")) break;
            Kit.click(c, "More ▶");
        }
        Kit.click(c, label);
    }

    private static boolean highlightOn() {
        return c.computeOnClient(mc -> {
            try {
                var f = Class.forName("dev.buildingmod.macro.editor.EditorState").getDeclaredField("highlight");
                f.setAccessible(true);
                return f.getBoolean(null);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The message line at the bottom of the editor. */
    private static String editorMessage() {
        return c.computeOnClient(mc -> {
            try {
                var s = mc.gui.screen();
                if (s == null) return "(no screen)";
                var f = s.getClass().getDeclaredField("message");
                f.setAccessible(true);
                return String.valueOf(f.get(s));
            } catch (ReflectiveOperationException e) {
                return "?";
            }
        });
    }
}
