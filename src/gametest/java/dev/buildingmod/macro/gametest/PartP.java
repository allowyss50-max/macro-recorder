package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.part.PartFilter;
import dev.buildingmod.macro.part.PartScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * TEST_GUIDE part "v4 – Build only a part" (P1–P8): the real "✂ Build a part" screen with its buttons and
 * number boxes, then P+S builds only the chosen layers and the end check counts only them.
 *
 * The build: 5 wide (x -2..2), 3 long (z 2..4); layers 1 and 2 are full (15 blocks each), layer 3 only covers
 * the west 3 columns (9 blocks). 39 blocks in all, so the east end of layer 3 is an empty corner (P7).
 */
@SuppressWarnings("UnstableApiUsage")
final class PartP extends TestWorld {
    private static final BlockPos FEET = new BlockPos(0, Y, 0);
    /** Number boxes in screen order: layers from/to, west→east from/to, north→south from/to. */
    private static final int Y_LO = 0, Y_HI = 1, X_LO = 2, X_HI = 3;

    @Override
    void run() {
        boolean clearFirst = Settings.clearAreaFirst, check = Settings.checkBuildAtEnd, fix = Settings.autoFixBuild;
        Settings.clearAreaFirst = false;
        Settings.checkBuildAtEnd = true;
        Settings.autoFixBuild = true;
        MacroProgram before = c.computeOnClient(mc -> Services.selected);
        try {
            steps();
        } finally {
            Settings.clearAreaFirst = clearFirst;
            Settings.checkBuildAtEnd = check;
            Settings.autoFixBuild = fix;
            Kit.closeScreen(c);
            c.runOnClient(mc -> Services.selected = before);
        }
    }

    private static MacroProgram build() {
        List<MacroAction> acts = new ArrayList<>();
        for (int y = 0; y < 3; y++)
            for (int z = 2; z <= 4; z++)
                for (int x = -2; x <= (y < 2 ? 2 : 0); x++) acts.add(Progs.place(x, y, z, "minecraft:stone"));
        return Progs.at("p-house", FEET, acts);
    }

    private void steps() {
        Checks.check("P8", "Build a part with nothing selected says so and what to do", () -> {
            c.runOnClient(mc -> Services.selected = null);
            open();
            click("✔ Use");
            String msg = message();
            Checks.expect(msg.contains("Nothing is selected"), "message: " + msg);
            Checks.expect(!msg.contains("(K)"), "points to the old K key: " + msg);
            Kit.closeScreen(c);
        });

        MacroProgram whole = build();
        Checks.check("P1", "shows the size, three rows of numbers and a map", () -> {
            c.runOnClient(mc -> Services.selected = whole);
            open();
            int[] size = ints("size");
            Checks.expect(size[0] == 3 && size[1] == 5 && size[2] == 3, "size (high, wide, long) = "
                    + size[0] + ", " + size[1] + ", " + size[2] + " (want 3, 5, 3)");
            Checks.expect(c.computeOnClient(mc -> boxes(mc.gui.screen()).size()) == 6, "not 6 number boxes");
            boolean[][] map = c.computeOnClient(mc -> (boolean[][]) field(mc.gui.screen(), "mapCells"));
            Checks.expect(map.length == 5 && map[0].length == 3, "map is " + map.length + " x " + (map.length == 0 ? 0 : map[0].length));
            Checks.expect(count() == 39, "block count " + count() + " (want 39)");
            c.takeScreenshot("feature-p1-build-a-part");
        });

        Checks.check("P2", "layers 1-2: selected, P+S builds only them, the end check only checks them", () -> {
            Kit.type(c, Y_HI, "2");
            click("✔ Use");
            String msg = message();
            MacroProgram sel = c.computeOnClient(mc -> Services.selected);
            Checks.expect(sel != null && sel.name().equals("p-house (layers 1-2)"), "selected: " + (sel == null ? null : sel.name()));
            Checks.expect(msg.contains("Selected") && msg.contains("(layers 1-2)") && msg.contains("30 blocks"), "message: " + msg);
            Checks.expect(PartFilter.placed(sel).size() == 30, "the part places " + PartFilter.placed(sel).size());
            Kit.closeScreen(c);

            clearArea();
            goHome();
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start; messages: " + Kit.messages(c));
            Checks.expect(Kit.waitUntil(c, 20 * 60, () -> !Kit.running()), "still building after 60 s");
            String bad = layers();
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad + "; messages: " + Kit.messages(c));
            Checks.expect(Kit.waitUntil(c, 40, () -> Kit.told(c, "build check", "30 blocks")),
                    "end check did not report 30 blocks; messages: " + Kit.messages(c));
        });

        Checks.check("P3", "Layer above picks one layer at a time, going up", () -> {
            open();
            int[] lo = ints("lo"), hi = ints("hi");
            Checks.expect(lo[0] == 1 && hi[0] == 2, "did not remember layers 1-2: " + lo[0] + "-" + hi[0]);
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                clickAny("Layer above", "Upper");
                seen.add(ints("lo")[0] + "-" + ints("hi")[0] + ":" + count());
            }
            Checks.expect(seen.equals(List.of("2-2:15", "3-3:9", "3-3:9")), "layers after each click: " + seen);
            clickAny("Everything", "All");
            clickAny("Layer above", "Upper");
            Checks.expect(ints("lo")[0] == 1 && ints("hi")[0] == 1, "from all layers: " + ints("lo")[0] + "-" + ints("hi")[0]);
            clickAny("Layer above", "Upper");
            Checks.expect(ints("lo")[0] == 2 && ints("hi")[0] == 2, "second click: " + ints("lo")[0] + "-" + ints("hi")[0]);
        });

        Checks.check("P4", "West → East 1-3: map shows a strip, the rest is grey", () -> {
            clickAny("Everything", "All");
            Kit.type(c, X_LO, "1");
            Kit.type(c, X_HI, "3");
            int[] lo = ints("lo"), hi = ints("hi");
            Checks.expect(lo[1] == 1 && hi[1] == 3, "west→east " + lo[1] + "-" + hi[1]);
            Checks.expect(count() == 27, "block count " + count() + " (want 27)");
            c.takeScreenshot("feature-p4-strip");
        });

        Checks.check("P5", "a number that is too big stops at the biggest possible one", () -> {
            Kit.type(c, X_HI, "999");
            Checks.expect(ints("hi")[1] == 5, "to = " + ints("hi")[1]);
            String shown = c.computeOnClient(mc -> boxes(mc.gui.screen()).get(X_HI).getValue());
            Checks.expect(shown.equals("5"), "the box still shows " + shown);
            Kit.type(c, Y_LO, "0");
            String low = c.computeOnClient(mc -> boxes(mc.gui.screen()).get(Y_LO).getValue());
            Checks.expect(ints("lo")[0] == 1 && low.equals("1"), "0 in a from box: value " + ints("lo")[0] + ", shows " + low);
        });

        Checks.check("P6", "Whole build selects everything again", () -> {
            click("Whole build");
            String msg = message();
            Checks.expect(c.computeOnClient(mc -> Services.selected) == whole, "the whole build is not selected");
            Checks.expect(msg.contains("whole build") && msg.contains("39 blocks"), "message: " + msg);
        });

        Checks.check("P7", "a part with no blocks is refused and nothing changes", () -> {
            Kit.type(c, Y_LO, "3");
            Kit.type(c, Y_HI, "3");
            Kit.type(c, X_LO, "5");
            Kit.type(c, X_HI, "5");
            Checks.expect(count() == 0, "block count " + count());
            click("✔ Use");
            String msg = message();
            Checks.expect(msg.contains("no blocks in this part"), "message: " + msg);
            Checks.expect(c.computeOnClient(mc -> Services.selected) == whole, "the selection changed");
        });
        Kit.closeScreen(c);
    }

    /** Layers 1-2 stone, layer 3 air (only the part was built). */
    private static String layers() {
        StringBuilder bad = new StringBuilder();
        for (int y = 0; y < 3; y++)
            for (int z = 2; z <= 4; z++)
                for (int x = -2; x <= 2; x++) {
                    String want = y < 2 ? "minecraft:stone" : "minecraft:air";
                    String got = Kit.block(server, new BlockPos(x, Y + y, z));
                    if (!got.equals(want)) bad.append(x).append(',').append(y).append(',').append(z).append('=').append(got).append(' ');
                }
        return bad.toString();
    }

    private static void open() {
        c.setScreen(() -> new PartScreen(null));
        c.waitTicks(3);
        Checks.expect(Kit.screenName(c).equals("PartScreen"), "opened " + Kit.screenName(c));
    }

    private static void click(String label) {
        Kit.click(c, label);
    }

    private static void clickAny(String wide, String narrow) {
        Kit.click(c, Kit.hasButton(c, wide) ? wide : narrow);
    }

    private static String message() {
        return c.computeOnClient(mc -> (String) field(mc.gui.screen(), "message"));
    }

    private static int count() {
        return c.computeOnClient(mc -> (Integer) field(mc.gui.screen(), "partCount"));
    }

    /** lo / hi / size of the screen: index 0 layers, 1 west→east, 2 north→south. */
    private static int[] ints(String name) {
        return c.computeOnClient(mc -> ((int[]) field(mc.gui.screen(), name)).clone());
    }

    private static List<EditBox> boxes(Screen s) {
        List<EditBox> out = new ArrayList<>();
        for (AbstractWidget w : Kit.widgets(s)) if (w instanceof EditBox e) out.add(e);
        return out;
    }

    private static Object field(Object o, String name) {
        try {
            Field f = PartScreen.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no field " + name + " on " + o, e);
        }
    }
}
