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

/** TEST_GUIDE part E (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartE extends TestWorld {
    @Override
    void run() {
        // F8 loop from part B stays on (as it should for the player); these checks want single runs
        c.runOnClient(mc -> {
            MacroServices.playback.setLoop(false);
            ((ActionExecutor) Services.executor).setLoop(false);
        });
        PartF.closeContainer();
        Checks.check("E1", "Homes screen: white bed New row, one row per saved home", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.HomesScreen(null));
            c.waitTicks(5);
            Checks.expect(Kit.hasButton(c, "✚ Set a new home") || Kit.hasButton(c, "✚ New home"), "no New home button: " + Kit.labels(c));
            int rows = c.computeOnClient(mc -> {
                int n = 0;
                for (var w : Kit.widgets(mc.gui.screen()))
                    if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("Set again")) n++;
                return n;
            });
            int saved = HomesInit.store().all().size();
            // one page of rows: none when nothing is saved (the empty list), never more rows than homes
            Checks.expect((saved == 0) == (rows == 0) && rows <= saved, rows + " rows for " + saved + " saved homes");
            Kit.closeScreen(c);
        });
        Checks.check("E2", "H, countdown, /home base: home saved", () -> {
            Kit.cmd(server, "tp @a 40.5 " + Y + " 40.5");
            c.waitTicks(5);
            c.runOnClient(mc -> mc.player.connection.sendCommand("sethome base"));
            c.waitTicks(5);
            goHome();
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_H);
            c.waitTicks(70); // 3-2-1
            c.runOnClient(mc -> mc.player.connection.sendCommand("home base"));
            boolean saved = Kit.waitUntil(c, 20 * 8, () -> HomesInit.store().get("base").isPresent());
            Checks.expect(saved, "home not saved; messages: " + Kit.messages(c));
            var h = HomesInit.store().get("base").get();
            Checks.expect(Math.abs(h.x() - 40) <= 1 && Math.abs(h.z() - 40) <= 1, "saved at " + h);
        });
        Checks.check("E3", "Homes screen lists it", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.HomesScreen(null));
            c.waitTicks(5);
            Checks.expect(Kit.hasButton(c, "Set again") || Kit.hasButton(c, "Delete"), "no home row: " + Kit.labels(c));
            c.takeScreenshot("feature-e3-homes");
        });
        Checks.check("E4", "home moved on the server, Set again: the spot changes", () -> {
            Checks.expect(HomesInit.store().get("base").isPresent(), "no home \"base\" from E2");
            Kit.cmd(server, "tp @a 60.5 " + Y + " 60.5");
            c.waitTicks(5);
            c.runOnClient(mc -> mc.player.connection.sendCommand("sethome base"));
            c.waitTicks(5);
            goHome();
            int before = HomesInit.store().all().size();
            Kit.clearMessages(c);
            Kit.click(c, "Set again"); // the E3 screen is still open
            Checks.expect(Kit.screenName(c).isEmpty(), "screen did not close: " + Kit.screenName(c));
            c.waitTicks(70); // 3-2-1
            c.runOnClient(mc -> mc.player.connection.sendCommand("home base"));
            boolean moved = Kit.waitUntil(c, 20 * 8,
                    () -> HomesInit.store().get("base").map(h -> Math.abs(h.x() - 60) <= 1 && Math.abs(h.z() - 60) <= 1).orElse(false));
            Checks.expect(moved, "spot not updated: " + HomesInit.store().get("base") + "; messages: " + Kit.messages(c));
            Checks.expect(HomesInit.store().all().size() == before, "Set again added a home instead of replacing it");
            goHome();
            c.setScreen(() -> new dev.buildingmod.macro.ui.HomesScreen(null));
            c.waitTicks(5);
        });
        Checks.check("E7", "Delete a home (twice)", () -> {
            int n = HomesInit.store().all().size();
            Kit.click(c, "Delete");
            Kit.click(c, "Sure");
            Checks.expect(HomesInit.store().all().size() == n - 1, "still " + HomesInit.store().all().size() + " homes");
            Kit.closeScreen(c);
        });
        Checks.manual("E5", "H with your server's home menu", "depends on the server's /home menu");
        Checks.check("E6", "task far away (>100 blocks) near a home: teleports there first", () -> {
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            // a home here (to come back) and one next to the far build, both known to the server and the mod
            TestServerCommands.HOMES.put("here", new double[]{0.5, Y, 0.5});
            TestServerCommands.HOMES.put("far", new double[]{300.5, Y, 0.5});
            try {
                HomesInit.store().put(new dev.buildingmod.macro.homes.Home("here", "minecraft:overworld", 0, Y, 0,
                        List.of(dev.buildingmod.macro.homes.TeleportStep.command("home here", 0)), 60, System.currentTimeMillis()));
                HomesInit.store().put(new dev.buildingmod.macro.homes.Home("far", "minecraft:overworld", 300, Y, 0,
                        List.of(dev.buildingmod.macro.homes.TeleportStep.command("home far", 0)), 60, System.currentTimeMillis()));
            } catch (java.io.IOException e) {
                throw new AssertionError("could not save the homes", e);
            }
            Kit.cmd(server, "fill 296 " + Y + " -4 308 " + (Y + 4) + " 4 minecraft:air");
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.clearMessages(c);
            String why = PartF.runAndWait(Progs.placed("far build", new BlockPos(0, Y, 0), new BlockPos(304, Y, 0),
                    List.of(Progs.place(0, 0, 2, "minecraft:stone"), Progs.place(1, 0, 2, "minecraft:stone"))), 60);
            double x = c.computeOnClient(mc -> mc.player.getX());
            String b = Kit.block(server, new BlockPos(305, Y, 2));
            HomesInit.store().remove("here");
            HomesInit.store().remove("far");
            goHome();
            Checks.expect(b.equals("minecraft:stone"), "not built at the far spot (" + b + "), player x=" + x
                    + "; stop reason: " + why + "; messages: " + Kit.messages(c));
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
            Checks.expect(x > 250, "player is at x=" + x + ", did not travel");
            Checks.expect(TestServerCommands.HOME_USES.getOrDefault("far", 0) > 0, "walked instead of /home far");
        });
        goHome();
    }
}
