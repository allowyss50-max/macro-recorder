package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.queue.QueueInit;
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

/** TEST_GUIDE part H (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartH extends TestWorld {
    @Override
    void run() {
        Checks.check("H1", "K with no files explains where to put them", () -> {
            Kit.combo(c, InputConstants.KEY_B);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SchematicScreen")),
                    "K opened " + Kit.screenName(c));
            // The empty screen points at config/macrorecorder/schematics/: that folder must exist to copy files into.
            Checks.expect(Files.isDirectory(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                    .resolve("macrorecorder").resolve("schematics")), "the schematics folder the screen names does not exist");
            c.takeScreenshot("feature-h1-schematics");
            Kit.closeScreen(c);
        });
        Checks.check("H5", "P+Q queue: add from the list and the selection, reorder with ▲▼, change ×", () -> {
            MacroProgram first = ProgramCodec.renamed(recorded, "ci-queue-first");
            MacroProgram second = ProgramCodec.renamed(recorded, "ci-queue-second");
            c.runOnClient(mc -> {
                QueueInit.queue().clear();
                QueueInit.queue().clearCurrent();
                Services.selected = null;
            });
            Kit.combo(c, InputConstants.KEY_Q);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("QueueScreen")),
                    "P+Q opened " + Kit.screenName(c));
            Checks.expect(!c.computeOnClient(mc -> queueStartActive(mc)), "▶ Start is clickable with an empty queue");

            // ✚ From list…: adds a saved recording to the end; ✖ takes it out again.
            Kit.click(c, Kit.hasButton(c, "✚ From") ? "✚ From" : "✚ List"); // the label may be cut: "✚ From lis…"
            Checks.expect(Kit.screenName(c).equals("QueueLibraryScreen"), "From list opened " + Kit.screenName(c));
            if (Kit.hasButton(c, "✚ Add")) {
                Kit.click(c, "✚ Add");
                Checks.expect(queueNames().size() == 1, "✚ Add from the list: queue holds " + queueNames());
            }
            Kit.click(c, "✔ Back");
            Checks.expect(Kit.screenName(c).equals("QueueScreen"), "Back went to " + Kit.screenName(c));
            if (!queueNames().isEmpty()) {
                Kit.click(c, "✖", 0); // the row's ✖ comes before "✖ Clear" at the bottom
                Checks.expect(queueNames().isEmpty(), "✖ did not take it out: " + queueNames());
            }

            // ✚ Selected twice: first, then second.
            String addSel = Kit.hasButton(c, "✚ Selected") ? "✚ Selected" : "✚ Picked";
            c.runOnClient(mc -> Services.selected = first);
            Kit.click(c, addSel);
            c.runOnClient(mc -> Services.selected = second);
            Kit.click(c, addSel);
            c.runOnClient(mc -> Services.selected = null);
            Checks.expect(queueNames().equals(List.of("ci-queue-first", "ci-queue-second")), "after adding: " + queueNames());

            // ▼ on the top row, ▲ on the bottom row (the only active ones), then ▼ again.
            Kit.click(c, "▼", 0);
            Checks.expect(queueNames().equals(List.of("ci-queue-second", "ci-queue-first")), "after ▼: " + queueNames());
            Kit.click(c, "▲", 0);
            Checks.expect(queueNames().equals(List.of("ci-queue-first", "ci-queue-second")), "after ▲: " + queueNames());
            Kit.click(c, "▼", 0);
            Checks.expect(queueNames().equals(List.of("ci-queue-second", "ci-queue-first")), "after ▼ again: " + queueNames());

            // × with + and - on the top row.
            Kit.click(c, "+", 0);
            int up = c.computeOnClient(mc -> QueueInit.queue().list().get(0).repetitions());
            Kit.click(c, "-", 0);
            int down = c.computeOnClient(mc -> QueueInit.queue().list().get(0).repetitions());
            Checks.expect(up == 2 && down == 1, "× went 1 → " + up + " → " + down + " (want 2 then 1)");
            Checks.expect(c.computeOnClient(mc -> queueStartActive(mc)), "▶ Start is not clickable with 2 tasks");
            c.takeScreenshot("feature-h5-queue");
        });
        Kit.closeScreen(c);
        Checks.check("H6", "▶ Start runs the first, then the second by itself; Now running at the top", () -> {
            Checks.expect(queueNames().size() == 2, "H5 failed, queue holds " + queueNames());
            Kit.closeScreen(c);
            clearArea();
            goHome();
            c.runOnClient(mc -> Services.selected = null);
            List<String> started = new java.util.concurrent.CopyOnWriteArrayList<>();
            RunListener spy = new RunListener() {
                @Override
                public void started(net.minecraft.client.Minecraft mc, MacroProgram program, BuildRun run, Start how) {
                    if (how == Start.NEW) started.add(program.name());
                }
            };
            V4Services.listeners.add(spy);
            try {
                Kit.combo(c, InputConstants.KEY_Q);
                Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("QueueScreen")), "P+Q opened " + Kit.screenName(c));
                Kit.click(c, "▶ Start");
                Checks.expect(Kit.screenName(c).isEmpty(), "Start did not close the queue: " + Kit.screenName(c));
                Checks.expect(Kit.waitUntil(c, 40, Kit::running), "Start did not start anything");
                String now = c.computeOnClient(mc -> {
                    MacroProgram cur = QueueInit.queue().current();
                    return cur == null ? "none" : cur.name();
                });
                Checks.expect(now.equals("ci-queue-second"), "Now running shows " + now + ", want ci-queue-second (top row)");
                boolean two = Kit.waitUntil(c, 20 * 90, () -> started.size() >= 2 && !Services.executor.isRunning());
                Checks.expect(two, "ran " + started + " of 2 queued tasks; stop reason: " + Services.executor.lastStopReason());
                Checks.expect(started.equals(List.of("ci-queue-second", "ci-queue-first")), "ran in this order: " + started);
                // When the queue ran out, the screen still names the last task ("Last: … ✔ finished").
                Kit.combo(c, InputConstants.KEY_Q);
                c.waitTicks(3);
                c.takeScreenshot("feature-h6-queue-finished");
                Kit.closeScreen(c);
                String last = c.computeOnClient(mc -> {
                    MacroProgram cur = QueueInit.queue().current();
                    return cur == null ? "none" : cur.name();
                });
                Checks.expect(last.equals("ci-queue-first"), "after the queue ran out the screen shows Last: " + last);
            } finally {
                V4Services.listeners.remove(spy);
                Kit.combo(c, InputConstants.KEY_X);
                c.runOnClient(mc -> {
                    QueueInit.queue().clear();
                    QueueInit.queue().clearCurrent();
                    Services.selected = recorded;
                });
            }
        });
        schematic();
    }

    private List<String> queueNames() {
        return c.computeOnClient(mc -> QueueInit.queue().list().stream().map(MacroProgram::name).toList());
    }

    private static boolean queueStartActive(net.minecraft.client.Minecraft mc) {
        for (var w : Kit.widgets(mc.gui.screen())) {
            if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().startsWith("▶ Start")) return b.active;
        }
        return false;
    }

    // ---- H2-H4: a real .litematic, loaded from the K screen, checked, built from a staging chest ----

    private static final BlockPos AT = new BlockPos(6, Y, 6);     // where the player stands for "Load here"
    private static final BlockPos CHEST = new BlockPos(3, Y, 7);  // staging chest next to the build
    private static final List<String> ITEMS =
            List.of("minecraft:stone", "minecraft:oak_planks", "minecraft:oak_stairs", "minecraft:torch");

    private void schematic() {
        Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                .resolve("macrorecorder").resolve("schematics").resolve("ci_hut.litematic");
        final boolean[] loaded = {false};
        Checks.check("H2", "a .litematic file loads with Load here", () -> {
            Kit.closeScreen(c); // a failed check before may have left a screen open
            LitematicFixture.write(file);
            clearArea();
            Kit.cmd(server, "tp @a " + (AT.getX() + 0.5) + " " + Y + " " + (AT.getZ() + 0.5) + " 0 35");
            c.waitTicks(5);
            c.runOnClient(mc -> Services.selected = null);
            Kit.combo(c, InputConstants.KEY_B);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SchematicScreen")), "K opened " + Kit.screenName(c));
            Kit.click(c, "↻ Refresh");
            Kit.click(c, "⬇ Load here");
            c.waitTicks(3);
            c.takeScreenshot("feature-h2-schematic-loaded");
            MacroProgram p = c.computeOnClient(mc -> Services.selected);
            Checks.expect(p != null, "nothing selected after Load here; buttons: " + Kit.labels(c));
            Checks.expect(LitematicFixture.NAME.equals(p.name()), "loaded name is \"" + p.name() + "\"");
            int blocks = Kit.count(p, a -> a instanceof MacroAction.PlaceBlock);
            Checks.expect(blocks == LitematicFixture.BLOCKS.size(), "loaded " + blocks + " blocks, the file has "
                    + LitematicFixture.BLOCKS.size());
            Checks.expect(p.segments().size() == 2, "expected 2 regions, got " + p.segments().size());
            loaded[0] = true;
        });
        Checks.check("H4", "Save to my list puts it in My recordings", () -> {
            Checks.expect(loaded[0], "H2 failed, nothing to save");
            Kit.click(c, "☰ Save to my list");
            Kit.closeScreen(c);
            List<String> names = c.computeOnClient(mc -> {
                try {
                    return Services.library.names();
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
            Checks.expect(names.stream().anyMatch(n -> n.contains(LitematicFixture.NAME)), "not in My recordings: " + names);
        });
        Checks.check("H3", "Check materials counts the staging chest, P+S builds it from the chest", () -> {
            Checks.expect(loaded[0], "H2 failed, nothing to build");
            Kit.closeScreen(c);
            // Survival with an empty inventory: everything has to come out of the staging chest.
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "effect give @a minecraft:saturation 600 1 true");
            Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:chest");
            int slot = 0;
            for (String id : ITEMS) {
                int n = id.endsWith("stone") ? 16 : id.endsWith("planks") ? 16 : 4;
                Kit.cmd(server, "item replace block " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ()
                        + " container." + slot++ + " with " + id + " " + n);
                c.runOnClient(mc -> {
                    ItemSources.addChest(id, new ItemSources.ChestSource("minecraft:overworld",
                            CHEST.getX(), CHEST.getY(), CHEST.getZ(), "Chest"));
                    ItemSources.setActive(id, ItemSources.Kind.CHEST);
                });
            }
            // Open the chest once by hand (look at it, right-click) so the mod sees what is inside.
            c.runOnClient(mc -> {
                var eye = mc.player.getEyePosition();
                var to = net.minecraft.world.phys.Vec3.atCenterOf(CHEST).subtract(eye);
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance())));
            });
            c.waitTicks(3);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            Checks.expect(Kit.waitUntil(c, 40, () -> Kit.screen(c)
                    instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen), "the chest did not open: " + Kit.screenName(c));
            c.waitTicks(5);
            Kit.closeScreen(c);

            // Check materials: needs the whole hut, all of it is in the chest, nothing missing.
            c.setScreen(() -> new dev.buildingmod.macro.ui.DryRunScreen(null));
            c.waitTicks(3);
            c.takeScreenshot("feature-h3-check-materials");
            java.util.Map<String, Integer> need = c.computeOnClient(mc -> V3Services.materials.required(mc, Services.selected));
            java.util.Map<String, Integer> have = c.computeOnClient(mc -> V3Services.materials.available(mc));
            java.util.Map<String, Integer> want = new java.util.TreeMap<>();
            for (LitematicFixture.Block b : LitematicFixture.BLOCKS) want.merge(b.id(), 1, Integer::sum);
            Checks.expect(need.equals(want), "Need " + need + ", expected " + want);
            for (String id : ITEMS) {
                Checks.expect(have.getOrDefault(id, 0) >= want.get(id), "Have " + have.getOrDefault(id, 0) + " " + id
                        + " (chest not counted?) all: " + have);
            }

            // Start from the screen and wait for the build.
            Kit.clearMessages(c);
            Kit.click(c, "▶ Start");
            Checks.expect(Kit.waitUntil(c, 40, Kit::running), "Start did not start the build; " + Kit.messages(c));
            Kit.waitUntil(c, 20 * 120, () -> !Kit.running());
            String msgs = Kit.messages(c);
            c.takeScreenshot("feature-h3-schematic-built");
            Kit.combo(c, InputConstants.KEY_X);

            StringBuilder bad = new StringBuilder();
            for (LitematicFixture.Block b : LitematicFixture.BLOCKS) {
                BlockPos w = AT.offset(b.x(), b.y(), b.z());
                String got = Kit.block(server, w);
                if (!got.equals(b.id())) bad.append(w.toShortString()).append("=").append(got).append(" (want ").append(b.id()).append(") ");
            }
            BlockPos stairs = AT.offset(1, 1, 1);
            String st = server.computeOnServer(s -> s.overworld().getBlockState(stairs).toString());
            if (st.contains("oak_stairs") && !st.contains("facing=north")) bad.append("stairs face the wrong way: ").append(st);
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad + "; messages: " + msgs);
        });
        Kit.closeScreen(c);
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:air");
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
        c.runOnClient(mc -> {
            for (String id : ITEMS) {
                ItemSources.Entry e = ItemSources.get(id);
                if (e != null && e.chests != null) {
                    for (int i = e.chests.size() - 1; i >= 0; i--) {
                        ItemSources.ChestSource cs = e.chests.get(i);
                        if (cs.x() == CHEST.getX() && cs.y() == CHEST.getY() && cs.z() == CHEST.getZ()) ItemSources.removeChest(id, i);
                    }
                }
            }
            Services.selected = recorded;
        });
        clearArea();
        goHome();
    }
}
