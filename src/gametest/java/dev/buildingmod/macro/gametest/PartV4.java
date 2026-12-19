package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.drill.SpecialTool;
import dev.buildingmod.macro.drill.SpecialTools;
import dev.buildingmod.macro.exec.ActionExecutor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * docs/TEST_GUIDE.md "v4 – Special tools" (D1–D9) and "v4 – Clear the area first" (A1–A6).
 * IDs are prefixed "v4-" because parts A and D of the guide use the same letters.
 *
 * A vanilla server has no drills: a "drill" here is a named pickaxe set up as a 3×3×3 tool. The checks
 * look at what the mod decides (does it hold the drill for this block?) in a real world with real
 * chests, water and terrain, and at what clearing breaks.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartV4 extends TestWorld {
    private static final BlockPos FEET = new BlockPos(0, Y, 0);
    private static final int DRILL_SLOT = 3, INSTA_SLOT = 4, PICK_SLOT = 2;

    @Override
    void run() {
        boolean clearFirst = Settings.clearAreaFirst, special = Settings.useSpecialTools, check = Settings.checkBuildAtEnd;
        int rd = c.computeOnClient(mc -> mc.options.renderDistance().get());
        List<SpecialTool> before = c.computeOnClient(mc -> List.copyOf(SpecialTools.all()));
        try {
            Settings.checkBuildAtEnd = false;
            c.runOnClient(mc -> {
                while (!SpecialTools.all().isEmpty()) SpecialTools.remove(0);
            });
            setUpTools();
            drills();
            clearing();
        } finally {
            Settings.clearAreaFirst = clearFirst;
            Settings.useSpecialTools = special;
            Settings.checkBuildAtEnd = check;
            c.runOnClient(mc -> {
                if (Services.executor.isRunning()) Services.executor.stop(mc, "test cleanup");
                mc.options.renderDistance().set(rd);
                while (!SpecialTools.all().isEmpty()) SpecialTools.remove(0);
                for (SpecialTool t : before) SpecialTools.add(t);
            });
            Kit.closeScreen(c);
            clearArea();
            goHome();
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        }
    }

    // ------------------------------------------------------------------ D1–D5: the screen

    private void setUpTools() {
        reset();
        give(DRILL_SLOT, Items.NETHERITE_PICKAXE, "Drill 3x3");
        give(INSTA_SLOT, Items.GOLDEN_PICKAXE, "Insta Pick");
        give(PICK_SLOT, Items.DIAMOND_PICKAXE, null);
        select(DRILL_SLOT);

        Checks.check("v4-D1", "Tools → ⛏ Special tools opens; the drill in hand is not a special tool yet", () -> {
            Kit.key(c, InputConstants.KEY_P);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SettingsScreen")), "P opened " + Kit.screenName(c));
            Kit.click(c, "⛏ Special tools");
            Checks.expect(Kit.screenName(c).equals("SpecialToolsScreen"), "opened " + Kit.screenName(c));
            Checks.expect(c.computeOnClient(mc -> SpecialTools.of(mc.player.getMainHandItem()) == null),
                    "the drill counts as a special tool before it was added");
        });
        Checks.check("v4-D2", "Add the item in my hand: type and name filled in, 3x3 in the name gives 3×3×3", () -> {
            Kit.click(c, "✚ Add");
            List<String> boxes = editBoxes();
            Checks.expect(boxes.size() >= 2, "editor text boxes: " + boxes);
            Checks.expect(boxes.get(0).equals("minecraft:netherite_pickaxe"), "item type: " + boxes.get(0));
            Checks.expect(boxes.get(1).equals("Drill 3x3"), "name: " + boxes.get(1));
            Checks.expect(Kit.hasButton(c, "Breaks: 3×3×3"), "size not detected: " + Kit.labels(c));
            Kit.click(c, "✔ Save");
            List<SpecialTool> all = c.computeOnClient(mc -> SpecialTools.all());
            Checks.expect(all.size() == 1 && all.get(0).size() == 3, "saved: " + all);
        });
        Checks.check("v4-D3", "the drill in hand is now a 3×3×3 drill and a row in the list", () -> {
            String kind = c.computeOnClient(mc -> {
                SpecialTool t = SpecialTools.of(mc.player.getMainHandItem());
                return t == null ? "none" : t.kind();
            });
            Checks.expect(kind.equals("3×3×3 drill"), "hand: " + kind);
            Checks.expect(Kit.hasButton(c, "✎"), "no row with Edit: " + Kit.labels(c));
        });
        Checks.check("v4-D4", "an instamine tool: Instamine yes, Breaks 1 block, row \"Instamine\"", () -> {
            select(INSTA_SLOT);
            Kit.click(c, "✚ Add");
            Checks.expect(Kit.hasButton(c, "Instamine: yes"), "instamine not detected: " + Kit.labels(c));
            Checks.expect(Kit.hasButton(c, "Breaks: 1 block"), "size: " + Kit.labels(c));
            Kit.click(c, "✔ Save");
            String kind = c.computeOnClient(mc -> {
                SpecialTool t = SpecialTools.of(mc.player.getMainHandItem());
                return t == null ? "none" : t.kind();
            });
            Checks.expect(kind.equals("Instamine"), "hand: " + kind);
        });
        Checks.check("v4-D5", "the tools are saved and load again", () -> {
            List<SpecialTool> now = c.computeOnClient(mc -> SpecialTools.all());
            List<SpecialTool> loaded = c.computeOnClient(mc -> {
                SpecialTools.load();
                return SpecialTools.all();
            });
            Checks.expect(now.size() == 2 && loaded.equals(now), "before: " + now + " after loading: " + loaded);
        });
        Kit.closeScreen(c);
    }

    private static List<String> editBoxes() {
        return c.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (AbstractWidget w : Kit.widgets(mc.gui.screen())) if (w instanceof EditBox e) out.add(e.getValue());
            return out;
        });
    }

    // ------------------------------------------------------------------ D6–D9: when the drill is used

    /** Floor of stone x -2..2, z 4..6 and a 3-high pillar in the middle: box x -2..2, y 0..2, z 4..6. */
    private static MacroProgram build(String name, BlockPos origin) {
        List<MacroAction> acts = new ArrayList<>();
        for (int x = -2; x <= 2; x++) for (int z = 4; z <= 6; z++) acts.add(Progs.place(x, 0, z, "minecraft:stone"));
        acts.add(Progs.place(0, 1, 5, "minecraft:stone"));
        acts.add(Progs.place(0, 2, 5, "minecraft:stone"));
        return Progs.placed(name, FEET, origin, acts);
    }

    private static void fillBox(String block) {
        Kit.cmd(server, "fill -2 " + Y + " 4 2 " + (Y + 2) + " 6 minecraft:" + block);
        c.waitTicks(3);
    }

    /** Would the mod hold the drill to break target? (starts from slot 0 = stone) */
    private static boolean drillFor(BuildRun run, BlockPos target, boolean clearing) {
        return c.computeOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            boolean held = V4Services.breakTools.holdFor(mc, run, target, clearing);
            boolean area = SpecialTools.isArea(mc.player.getMainHandItem());
            mc.player.getInventory().setSelectedSlot(0);
            return held && area;
        });
    }

    private void drills() {
        reset();
        Kit.cmd(server, "gamemode survival @a");
        give(DRILL_SLOT, Items.NETHERITE_PICKAXE, "Drill 3x3");
        give(PICK_SLOT, Items.DIAMOND_PICKAXE, null);
        Kit.cmd(server, "item replace entity @a hotbar.4 with minecraft:air");
        Settings.useSpecialTools = true;
        c.runOnClient(mc -> {
            while (!SpecialTools.all().isEmpty()) SpecialTools.remove(0);
            SpecialTools.add(new SpecialTool("minecraft:netherite_pickaxe", "Drill 3x3", 3, false));
        });
        c.waitTicks(5);
        BuildRun run = BuildRun.of(build("v4-d7", FEET));
        BlockPos mid = new BlockPos(0, Y + 1, 5);

        Checks.check("v4-D6", "a mining recording (no build) mines with the drill", () -> {
            Checks.expect(c.computeOnClient(mc -> V4Services.breakTools.biggestAreaSize(mc)) == 3, "drill not found in the inventory");
            Kit.cmd(server, "fill -1 " + (Y + 1) + " 3 1 " + (Y + 1) + " 3 minecraft:stone");
            c.waitTicks(3);
            List<MacroAction> acts = new ArrayList<>();
            for (int x = -1; x <= 1; x++) acts.add(Progs.breakAt(x, 1, 3, "minecraft:stone"));
            boolean[] drill = {false};
            runSampling(Progs.at("v4-d6", FEET, acts), 20 * 20,
                    () -> drill[0] |= c.computeOnClient(mc -> SpecialTools.isArea(mc.player.getMainHandItem())));
            Checks.expect(drill[0], "the drill was never in the hand");
            String bad = notAir(-1, 1, Y + 1, 3);
            Checks.expect(bad.isEmpty(), "not mined: " + bad + "; messages: " + Kit.messages(c));
        });

        Checks.check("v4-D7a", "clearing a box of dirt with nothing around: the drill is used", () -> {
            fillBox("dirt");
            Checks.expect(drillFor(run, mid, true), "drill not used in the middle of the box");
        });
        Checks.check("v4-D7b", "building (not clearing): no drill where the build wants nothing", () -> {
            Checks.expect(!drillFor(run, mid, false), "drill used inside the build where its cube hits blocks the build doesn't own");
        });
        Checks.check("v4-D7c", "no drill when its cube would hit a wall/house outside the build", () -> {
            BlockPos edge = new BlockPos(2, Y + 1, 5);
            Checks.expect(drillFor(run, edge, true), "control: drill not used at the edge with only air outside");
            Kit.cmd(server, "fill 3 " + Y + " 4 3 " + (Y + 2) + " 6 minecraft:oak_planks");
            c.waitTicks(3);
            Checks.expect(!drillFor(run, edge, true), "drill used next to the house");
            Kit.cmd(server, "fill 3 " + Y + " 4 3 " + (Y + 2) + " 6 minecraft:air");
        });
        Checks.check("v4-D7d", "no drill when its cube would hit a chest", () -> {
            Kit.cmd(server, "setblock 1 " + (Y + 1) + " 5 minecraft:chest");
            c.waitTicks(3);
            Checks.expect(!drillFor(run, mid, true), "drill used next to a chest");
            Kit.cmd(server, "setblock 1 " + (Y + 1) + " 5 minecraft:dirt");
        });
        Checks.check("v4-D7e", "no drill when its cube would hit water", () -> {
            Kit.cmd(server, "setblock 1 " + (Y + 1) + " 5 minecraft:water");
            c.waitTicks(3);
            Checks.expect(!drillFor(run, mid, true), "drill used next to water");
            Kit.cmd(server, "setblock 1 " + (Y + 1) + " 5 minecraft:dirt");
        });
        Checks.check("v4-D7f", "no drill when its cube would take the block the player stands on", () -> {
            Kit.cmd(server, "tp @a 0.5 " + (Y + 3) + " 5.5");
            c.waitTicks(10);
            Checks.expect(!drillFor(run, mid, true), "drill used under the player's feet");
            goHome();
        });
        Checks.check("v4-D7g", "no drill on the bottom layer (its cube would dig the land under the build)", () -> {
            Checks.expect(!drillFor(run, new BlockPos(0, Y, 5), true), "drill used on the bottom layer: the ground below would go");
        });
        Checks.manual("v4-D8", "Baritone digs through a wall with a normal pickaxe, not the drill",
                "Baritone is not in the test client; the code now holds the best normal tool while Baritone digs");
        Checks.check("v4-D9", "\"Use drills\" OFF: it mines normally and never holds the drill", () -> {
            Settings.useSpecialTools = false;
            try {
                Kit.cmd(server, "fill -1 " + (Y + 1) + " 3 1 " + (Y + 1) + " 3 minecraft:stone");
                c.waitTicks(3);
                List<MacroAction> acts = new ArrayList<>();
                for (int x = -1; x <= 1; x++) acts.add(Progs.breakAt(x, 1, 3, "minecraft:stone"));
                boolean[] drill = {false};
                runSampling(Progs.at("v4-d9", FEET, acts), 20 * 30,
                        () -> drill[0] |= c.computeOnClient(mc -> SpecialTools.isArea(mc.player.getMainHandItem())));
                Checks.expect(!drill[0], "the drill was in the hand");
                String bad = notAir(-1, 1, Y + 1, 3);
                Checks.expect(bad.isEmpty(), "not mined: " + bad + "; messages: " + Kit.messages(c));
            } finally {
                Settings.useSpecialTools = true;
            }
        });
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "kill @e[type=item]");
    }

    // ------------------------------------------------------------------ A1–A6: clear the area first

    private void clearing() {
        reset();
        Settings.useSpecialTools = false;
        Settings.clearAreaFirst = true;
        MacroProgram prog = build("v4-clear", FEET);
        BuildRun run = BuildRun.of(prog);

        Checks.check("v4-A2", "the clear plan: only blocks inside the box, never chests, bedrock or right blocks; top first", () -> {
            setUpClearBox();
            List<BlockPos> plan = c.computeOnClient(mc -> V4Services.clearer.plan(mc, run));
            Checks.expect(plan != null && !plan.isEmpty(), "no plan: " + plan);
            int lastY = Integer.MAX_VALUE;
            for (BlockPos p : plan) {
                Checks.expect(run.inBox(p.getX(), p.getY(), p.getZ()), "breaks outside the box: " + p);
                Checks.expect(!p.equals(CHEST) && !p.equals(BEDROCK) && !p.equals(RIGHT), "breaks a kept block: " + p);
                Checks.expect(p.getY() <= lastY, "not top layer first: " + plan);
                lastY = p.getY();
            }
        });
        Checks.check("v4-A1", "P+S-style start: chat says it clears first, badge shows it, then the build stands", () -> {
            setUpClearBox();
            boolean[] badge = {false};
            runSampling(prog, 20 * 60, () -> badge[0] |= activity().startsWith("Clearing the area"));
            Checks.expect(Kit.told(c, "Clearing the build area first", "in the way"), "no chat line: " + Kit.messages(c));
            Checks.expect(badge[0], "badge never said \"Clearing the area\"");
            checkCleared("A1");
        });
        Checks.check("v4-A3", "with a drill: chat says how many breaks with the drill; nothing outside breaks", () -> {
            Settings.useSpecialTools = true;
            try {
                give(DRILL_SLOT, Items.NETHERITE_PICKAXE, "Drill 3x3");
                c.waitTicks(3);
                setUpClearBox(); // a 3×3×3 cube around (0, 1, 5) is all dirt: the drill fits there
                runSampling(prog, 20 * 60, () -> { });
                Checks.expect(Kit.told(c, "breaks with your 3×3×3 drill"), "no drill line: " + Kit.messages(c));
                Checks.expect(ringIntact(), "a block outside the box broke");
            } finally {
                Settings.useSpecialTools = false;
                Kit.cmd(server, "clear @a minecraft:netherite_pickaxe");
            }
        });
        Checks.check("v4-A5", "sand/gravel above the box: a second pass clears what fell in", () -> {
            setUpClearBox();
            Kit.cmd(server, "setblock 1 " + (Y + 3) + " 4 minecraft:sand");
            Kit.cmd(server, "setblock -1 " + (Y + 3) + " 5 minecraft:gravel");
            c.waitTicks(3);
            runSampling(prog, 20 * 60, () -> { });
            Checks.expect(Kit.told(c, "Clearing again"), "no second pass: " + Kit.messages(c));
            String left = "";
            for (BlockPos p : BlockPos.betweenClosed(new BlockPos(-2, Y, 4), new BlockPos(2, Y + 2, 6))) {
                String b = Kit.block(server, p);
                if (b.equals("minecraft:sand") || b.equals("minecraft:gravel")) left += " " + p.toShortString() + "=" + b;
            }
            Checks.expect(left.isEmpty(), "sand/gravel left in the build:" + left);
        });
        Checks.check("v4-A6", "\"Clear the area first\" OFF: no clearing, it builds right away", () -> {
            Settings.clearAreaFirst = false;
            try {
                setUpClearBox();
                boolean[] badge = {false};
                runSampling(prog, 20 * 60, () -> badge[0] |= activity().startsWith("Clearing the area"));
                Checks.expect(!Kit.told(c, "Clearing the build area"), "cleared anyway: " + Kit.messages(c));
                Checks.expect(!badge[0], "badge said \"Clearing the area\"");
                Checks.expect(Kit.block(server, new BlockPos(1, Y + 1, 5)).equals("minecraft:dirt"),
                        "a block the build doesn't care about was broken");
            } finally {
                Settings.clearAreaFirst = true;
            }
        });
        Checks.check("v4-A4", "a far build (not loaded): walks there first, then clears", () -> {
            // Small view distance so the build is out of sight, and far enough that walking takes over a minute.
            clearArea(); // the walls of the earlier checks stand in the straight line south
            goHome();
            c.runOnClient(mc -> mc.options.renderDistance().set(2));
            c.waitTicks(20);
            BlockPos far = new BlockPos(0, Y, 330);
            Kit.cmd(server, "forceload add -8 316 8 342");
            Kit.cmd(server, "fill -2 " + Y + " 334 2 " + (Y + 2) + " 336 minecraft:dirt");
            Kit.cmd(server, "forceload remove -8 316 8 342");
            c.waitTicks(10);
            MacroProgram farProg = build("v4-far", far);
            BuildRun farRun = BuildRun.of(farProg);
            Checks.expect(c.computeOnClient(mc -> V4Services.clearer.plan(mc, farRun)) == null,
                    "the far build is loaded already; the test needs it out of sight");
            Kit.clearMessages(c);
            c.runOnClient(mc -> Services.executor.start(mc, farProg));
            // A4 is about the start: it walks there (over a minute here) and then plans the clearing. Without
            // Baritone the straight-line walking to each block makes the clearing itself slow, so stop then.
            boolean planned = Kit.waitUntil(c, 20 * 150, () -> Kit.told(c, "Clearing the build area first")
                    || Kit.told(c, "Could not see the whole build area") || !Kit.running());
            long walked = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).elapsedTicks());
            c.runOnClient(mc -> {
                if (Services.executor.isRunning()) Services.executor.stop(mc, "test done");
            });
            Checks.expect(!Kit.told(c, "Could not see the whole build area"), "gave up walking: " + Kit.messages(c));
            Checks.expect(planned && Kit.told(c, "Clearing the build area first"), "did not clear: " + Kit.messages(c));
            Checks.LOG.info("[v4-A4] clearing planned after {} ticks of walking", walked);
            goHome();
        });
    }

    private static final BlockPos CHEST = new BlockPos(2, Y + 1, 6), BEDROCK = new BlockPos(-2, Y + 2, 6),
            RIGHT = new BlockPos(-2, Y, 4);

    /** Box full of dirt/grass, with a chest, bedrock and one block that is already right; a ring outside. */
    private static void setUpClearBox() {
        clearArea();
        goHome();
        Kit.cmd(server, "fill -2 " + Y + " 4 2 " + (Y + 2) + " 6 minecraft:dirt");
        Kit.cmd(server, "fill -2 " + (Y + 2) + " 4 2 " + (Y + 2) + " 4 minecraft:grass_block");
        Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:chest");
        Kit.cmd(server, "setblock " + BEDROCK.getX() + " " + BEDROCK.getY() + " " + BEDROCK.getZ() + " minecraft:bedrock");
        Kit.cmd(server, "setblock " + RIGHT.getX() + " " + RIGHT.getY() + " " + RIGHT.getZ() + " minecraft:stone");
        // blocks right outside the box (x = 3 and z = 7, and one on top); the front (z = 3) stays open
        Kit.cmd(server, "fill 3 " + Y + " 4 3 " + (Y + 2) + " 6 minecraft:cobblestone");
        Kit.cmd(server, "fill -2 " + Y + " 7 2 " + (Y + 2) + " 7 minecraft:cobblestone");
        Kit.cmd(server, "setblock 0 " + (Y + 3) + " 6 minecraft:cobblestone");
        Kit.cmd(server, "tp @a 0.5 " + Y + " 2.5 0 35");
        c.waitTicks(10);
        Kit.clearMessages(c);
    }

    private static boolean ringIntact() {
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(3, Y, 4), new BlockPos(3, Y + 2, 6)))
            if (!Kit.block(server, p).equals("minecraft:cobblestone")) return false;
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(-2, Y, 7), new BlockPos(2, Y + 2, 7)))
            if (!Kit.block(server, p).equals("minecraft:cobblestone")) return false;
        return Kit.block(server, new BlockPos(0, Y + 3, 6)).equals("minecraft:cobblestone");
    }

    /** After a clear + build: kept blocks stayed, the rest of the box is empty except the build. */
    private static void checkCleared(String id) {
        Checks.expect(ringIntact(), "a block outside the box broke");
        Checks.expect(Kit.block(server, CHEST).equals("minecraft:chest"), "the chest is gone");
        Checks.expect(Kit.block(server, BEDROCK).equals("minecraft:bedrock"), "the bedrock is gone");
        String wrong = "";
        for (BlockPos p : BlockPos.betweenClosed(new BlockPos(-2, Y + 1, 4), new BlockPos(2, Y + 2, 6))) {
            if (p.equals(CHEST) || p.equals(BEDROCK)) continue;
            boolean pillar = p.getX() == 0 && p.getZ() == 5;
            String want = pillar ? "minecraft:stone" : "minecraft:air";
            String got = Kit.block(server, p);
            if (!got.equals(want)) wrong += " " + p.toShortString() + "=" + got;
        }
        Checks.expect(wrong.isEmpty(), id + ": not cleared/built:" + wrong);
    }

    // ------------------------------------------------------------------ helpers

    private static void reset() {
        clearArea();
        goHome();
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "clear @a");
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        select(0);
        c.runOnClient(mc -> Services.selected = null);
        c.waitTicks(3);
    }

    private static void select(int slot) {
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(slot));
        c.waitTicks(2);
    }

    /** Puts an item (with a name, or null) in a hotbar slot, on the server so it really is there. */
    private static void give(int slot, Item item, String name) {
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayers().get(0);
            ItemStack st = new ItemStack(item);
            if (name != null) st.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            p.getInventory().setItem(slot, st);
            p.inventoryMenu.broadcastChanges();
        });
        c.waitTicks(5);
    }

    private static String activity() {
        String a = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).activity());
        return a == null ? "" : a;
    }

    private static String notAir(int x0, int x1, int y, int z) {
        String bad = "";
        for (int x = x0; x <= x1; x++) {
            String b = Kit.block(server, new BlockPos(x, y, z));
            if (!b.equals("minecraft:air")) bad += " " + x + "=" + b;
        }
        return bad.trim();
    }

    /** Runs p, calling sample every tick while it runs. */
    private static void runSampling(MacroProgram p, int timeout, Runnable sample) {
        c.runOnClient(mc -> Services.executor.start(mc, p));
        Checks.expect(c.computeOnClient(mc -> Kit.running()),
                "did not start: " + c.computeOnClient(mc -> Services.executor.lastStopReason()));
        boolean done = Kit.waitUntil(c, timeout, () -> {
            sample.run();
            return !Kit.running();
        });
        if (!done) {
            c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
            throw new AssertionError("still running after " + timeout + " ticks: " + activity());
        }
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; messages: " + Kit.messages(c));
    }
}
