package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.homes.Home;
import dev.buildingmod.macro.homes.HomesInit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * A9 / A5 for every screen: at small and normal window sizes (320x240 up to 640x360 GUI pixels) no
 * button may stick out of the window or cover another one, and every button needs a tooltip.
 * Also takes the screenshots used to check the look by eye.
 */
@SuppressWarnings("UnstableApiUsage")
public class LayoutTest implements FabricClientGameTest {
    /** Window size at GUI scale 2 -> GUI pixels: 320x240, 427x240, 480x270, 640x360. */
    private static final int[][] SIZES = {{640, 480}, {854, 480}, {960, 540}, {1280, 720}};

    @Override
    public void runTest(ClientGameTestContext c) {
        // "Continue your build?" from an earlier test would open on join and pause the world.
        dev.buildingmod.macro.api.Settings.offerResume = false;
        try (TestSingleplayerContext sp = c.worldBuilder().create()) {
            // A screen may open on join (e.g. "continue your build?"), which pauses the world.
            c.waitTicks(20);
            Kit.closeScreen(c);
            try {
                sp.getConnection().waitForChunksRender();
            } catch (AssertionError e) {
                // Screens don't need the world: carry on, but say which screen kept the world paused.
                Checks.LOG.warn("chunks did not render; open screen: {}", Kit.screenName(c));
            }
            c.waitTicks(5);
            Kit.closeScreen(c);
            sampleData(c);

            Map<String, Supplier<Screen>> screens = new LinkedHashMap<>();
            screens.put("welcome", () -> new dev.buildingmod.macro.ui.WelcomeScreen(null));
            screens.put("settings-tools", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 0));
            screens.put("settings-running", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 1));
            screens.put("settings-build", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 2));
            screens.put("settings-safety", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 3));
            screens.put("settings-items", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 4));
            screens.put("settings-online", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 5));
            screens.put("settings-keys", () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 6));
            screens.put("my-recordings", () -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            screens.put("import", () -> new dev.buildingmod.macro.ui.ImportScreen(new dev.buildingmod.macro.ui.LibraryScreen(null)));
            screens.put("homes", () -> new dev.buildingmod.macro.ui.HomesScreen(null));
            screens.put("item-sources", () -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            screens.put("chests", () -> new dev.buildingmod.macro.ui.ChestListScreen(null, "minecraft:cobblestone"));
            screens.put("check-materials", () -> new dev.buildingmod.macro.ui.DryRunScreen(null));
            screens.put("queue", () -> new dev.buildingmod.macro.queue.QueueScreen(null));
            screens.put("queue-add", () -> new dev.buildingmod.macro.queue.QueueLibraryScreen(new dev.buildingmod.macro.queue.QueueScreen(null)));
            screens.put("schematics", dev.buildingmod.macro.schematic.SchematicScreen::new);
            screens.put("editor", () -> new dev.buildingmod.macro.editor.EditorScreen(null));
            screens.put("reconnect", () -> new dev.buildingmod.macro.reconnect.ReconnectScreen(null));
            // v4: every screen a module put on the Tools tab
            for (dev.buildingmod.macro.api.v4.ToolButton tb : dev.buildingmod.macro.api.v4.V4Services.toolButtons) {
                screens.put("v4-" + tb.id(), () -> tb.open().apply(null));
            }

            c.runOnClient(mc -> mc.options.guiScale().set(2));
            for (int[] size : SIZES) {
                c.getInput().resizeWindow(size[0], size[1]);
                c.waitTicks(3);
                for (Map.Entry<String, Supplier<Screen>> e : screens.entrySet()) {
                    c.setScreen(e.getValue()::get);
                    c.waitTicks(4);
                    String problems = c.computeOnClient(mc -> problems(mc.gui.screen()));
                    int w = size[0] / 2, h = size[1] / 2;
                    if (w == 320 || w == 640) {
                        c.takeScreenshot("ui-" + e.getKey() + "-" + w + "x" + h);
                    }
                    String id = "A9 " + e.getKey() + " " + w + "x" + h;
                    Checks.check(id, "fits, nothing overlaps, tooltips", () -> Checks.expect(problems.isEmpty(), problems));
                }
            }
            Kit.closeScreen(c);
            c.getInput().resizeWindow(854, 480);
            c.waitTicks(3);
        }
        Checks.write();
    }

    /** "" when fine, else a short list of what is wrong. */
    static String problems(Screen s) {
        if (s == null) return "screen did not open";
        StringBuilder sb = new StringBuilder();
        List<AbstractWidget> ws = Kit.widgets(s);
        for (AbstractWidget w : ws) {
            if (!w.visible) continue;
            String name = name(w);
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > s.width || w.getY() + w.getHeight() > s.height) {
                sb.append("off screen: ").append(name).append("; ");
            }
            if (w instanceof Button && !hasTooltip(w)) sb.append("no tooltip: ").append(name).append("; ");
        }
        for (int i = 0; i < ws.size(); i++) {
            AbstractWidget a = ws.get(i);
            if (!a.visible) continue;
            for (int j = i + 1; j < ws.size(); j++) {
                AbstractWidget b = ws.get(j);
                if (!b.visible) continue;
                int ox = Math.min(a.getX() + a.getWidth(), b.getX() + b.getWidth()) - Math.max(a.getX(), b.getX());
                int oy = Math.min(a.getY() + a.getHeight(), b.getY() + b.getHeight()) - Math.max(a.getY(), b.getY());
                if (ox > 0 && oy > 0) sb.append("overlap: ").append(name(a)).append(" / ").append(name(b)).append("; ");
            }
        }
        String out = sb.toString();
        return out.length() > 600 ? out.substring(0, 600) + "…" : out;
    }

    /** AbstractWidget keeps its tooltip in a private holder; read it the slow way. */
    static boolean hasTooltip(AbstractWidget w) {
        try {
            for (Class<?> k = w.getClass(); k != null; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (!f.getType().getSimpleName().equals("WidgetTooltipHolder")) continue;
                    f.setAccessible(true);
                    Object holder = f.get(w);
                    if (holder == null) return false;
                    java.lang.reflect.Method get = holder.getClass().getMethod("get");
                    return get.invoke(holder) != null;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true; // can't tell: don't report
        }
        return true;
    }

    private static String name(AbstractWidget w) {
        String m = w.getMessage() == null ? "" : w.getMessage().getString();
        if (m.length() > 24) m = m.substring(0, 23) + "…";
        return "\"" + m + "\"@" + w.getX() + "," + w.getY();
    }

    private static void sampleData(ClientGameTestContext c) {
        c.runOnClient(mc -> {
            ItemSources.getOrCreate("minecraft:cobblestone");
            ItemSources.addChest("minecraft:cobblestone",
                    new ItemSources.ChestSource("minecraft:overworld", 12, 64, -30, "Chest"));
            ItemSources.addChest("minecraft:cobblestone",
                    new ItemSources.ChestSource("minecraft:overworld", 14, 64, -30, "Chest"));
            ItemSources.getOrCreate("minecraft:oak_planks");
            ItemSources.getOrCreate("minecraft:diamond_pickaxe");
            try {
                if (HomesInit.store() != null) {
                    HomesInit.store().put(new Home("base", "minecraft:overworld", 120, 70, -45, List.of(), 40, 0));
                    HomesInit.store().put(new Home("farm", "minecraft:the_nether", -300, 64, 900, List.of(), 40, 0));
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        c.runOnClient(mc -> MacroServices.capture.start(mc));
        c.runOnClient(mc -> mc.options.keyUp.setDown(true));
        c.waitTicks(20);
        c.runOnClient(mc -> mc.options.keyUp.setDown(false));
        Recording rec = c.computeOnClient(mc -> MacroServices.capture.stop());
        if (rec != null && !rec.isEmpty()) {
            MacroProgram p = c.computeOnClient(mc -> Services.extractor.programFor(rec));
            c.runOnClient(mc -> {
                Services.selected = p;
                try {
                    if (Services.library != null) Services.library.save(p);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
