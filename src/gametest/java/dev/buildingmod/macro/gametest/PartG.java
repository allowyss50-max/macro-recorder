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

/** TEST_GUIDE part G (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartG extends TestWorld {
    @Override
    void run() {
        // F8 loop from part B stays on (as it should for the player); these checks want single runs
        c.runOnClient(mc -> {
            MacroServices.playback.setLoop(false);
            ((ActionExecutor) Services.executor).setLoop(false);
        });
        PartF.closeContainer();
        Checks.check("G7", "settings stay as set after Done", () -> {
            boolean was = Settings.autoFight;
            c.setScreen(() -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 3));
            c.waitTicks(3);
            clickToggle(1); // Safety tab toggles: 0 eat, 1 fight mobs, 2 leave below 1 heart
            Kit.click(c, "✔ Done");
            Checks.expect(Settings.autoFight != was, "autoFight did not change");
            c.setScreen(() -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 3));
            c.waitTicks(3);
            clickToggle(1); // Safety tab toggles: 0 eat, 1 fight mobs, 2 leave below 1 heart
            Kit.click(c, "✔ Done");
            Checks.expect(Settings.autoFight == was, "could not switch it back");
        });
        Checks.check("G8", "letters in a number: red message, stays open; Cancel keeps the other changes out", () -> {
            boolean fight = Settings.autoFight;
            c.setScreen(() -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 3));
            c.waitTicks(3);
            clickToggle(1); // also change "fight mobs", then the bad number
            Kit.type(c, 0, "abc");
            Kit.click(c, "✔ Done");
            Checks.expect(Kit.screenName(c).equals("SettingsScreen"), "screen closed with a bad number");
            c.takeScreenshot("feature-g8-bad-number");
            Kit.click(c, "Cancel");
            Checks.expect(Settings.autoEatAtFood == 12 || Settings.autoEatAtFood > 0, "value broke: " + Settings.autoEatAtFood);
            Checks.expect(Settings.autoFight == fight, "Cancel after the red message still switched \"fight mobs\" to " + Settings.autoFight);
        });
        Checks.check("G1", "eats when hungry during a task", () -> {
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace entity @a hotbar.2 with minecraft:bread 16");
            clearArea();
            goHome();
            Kit.cmd(server, "effect give @a minecraft:hunger 20 120 true");
            Kit.waitUntil(c, 20 * 12, () -> c.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()) <= 10);
            Kit.cmd(server, "effect clear @a");
            int food0 = c.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
            c.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Services.selected = recorded;
            });
            Kit.combo(c, InputConstants.KEY_S);
            boolean ate = Kit.waitUntil(c, 20 * 30, () -> c.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()) > food0);
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(food0 <= 12, "could not make the player hungry (food " + food0 + ")");
            Checks.expect(ate, "did not eat (food " + food0 + " -> "
                    + c.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()) + ")");
        });
        Checks.check("G2", "fights a zombie that attacks", () -> {
            Kit.cmd(server, "difficulty easy");
            Kit.cmd(server, "item replace entity @a hotbar.3 with minecraft:iron_sword");
            Kit.cmd(server, "effect give @a minecraft:resistance 60 4 true");
            clearArea();
            goHome();
            Kit.cmd(server, "summon minecraft:zombie 0.5 " + Y + " 4.5 {PersistenceRequired:1b}");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.combo(c, InputConstants.KEY_S);
            boolean dead = Kit.waitUntil(c, 20 * 30, () -> server.computeOnServer(s ->
                    noZombies(s)));
            Kit.combo(c, InputConstants.KEY_X);
            Kit.cmd(server, "kill @e[type=minecraft:zombie]");
            Kit.cmd(server, "difficulty peaceful");
            Checks.expect(dead, "the zombie is still alive after 30 s");
        });
        Checks.check("G4", "digs out of gravel", () -> {
            clearArea();
            goHome();
            Kit.cmd(server, "item replace entity @a hotbar.4 with minecraft:iron_shovel");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.combo(c, InputConstants.KEY_S);
            c.waitTicks(10);
            // gravel right where the player stands now, up to above the head
            BlockPos at = c.computeOnClient(mc -> mc.player.blockPosition());
            Kit.cmd(server, "fill " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + at.getX() + " " + (at.getY() + 2)
                    + " " + at.getZ() + " minecraft:gravel");
            c.waitTicks(5);
            boolean buried = c.computeOnClient(mc -> mc.player.isInWall());
            boolean free = Kit.waitUntil(c, 20 * 20, () -> !c.computeOnClient(mc -> mc.player.isInWall())
                    && (Kit.running() || Services.executor.lastStopReason() == null || Services.executor.lastStopReason().isEmpty()));
            String dug = Kit.block(server, at.above());
            String why = Services.executor.lastStopReason();
            Kit.combo(c, InputConstants.KEY_X);
            Checks.LOG.info("[CHECK] G4 buried={} head block now={} stop reason='{}'", buried, dug, why);
            Checks.expect(free, "still in gravel after 20 s (or the task stopped: " + why + ")");
        });
        Checks.check("G4s", "buried in gravel in a 1-wide shaft (no way to step out): digs out", () -> {
            // In the open, vanilla already pushes the player out of the gravel (G4 above then never
            // buries anyone); walls all around make digging the only way out.
            clearArea();
            Kit.cmd(server, "fill -1 " + Y + " -1 1 " + (Y + 3) + " 1 minecraft:stone");
            Kit.cmd(server, "fill 0 " + Y + " 0 0 " + (Y + 3) + " 0 minecraft:air");
            goHome();
            Kit.cmd(server, "item replace entity @a hotbar.4 with minecraft:iron_shovel");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.combo(c, InputConstants.KEY_S);
            c.waitTicks(5);
            Kit.cmd(server, "fill 0 " + Y + " 0 0 " + (Y + 2) + " 0 minecraft:gravel");
            boolean buried = Kit.waitUntil(c, 10, () -> c.computeOnClient(mc -> mc.player.isInWall()));
            boolean free = Kit.waitUntil(c, 20 * 20, () -> !c.computeOnClient(mc -> mc.player.isInWall()));
            String why = Services.executor.lastStopReason();
            float hp = c.computeOnClient(mc -> mc.player.getHealth());
            Kit.combo(c, InputConstants.KEY_X);
            Checks.LOG.info("[CHECK] G4s buried={} free={} health={} stop reason='{}'", buried, free, hp, why);
            clearArea();
            goHome();
            Checks.expect(buried, "the gravel did not bury the player (test setup)");
            Checks.expect(free, "still in gravel after 20 s (stop reason: " + why + ")");
        });
        Checks.check("G5", "stuck in front of a wall: stops and says why", () -> {
            int keep = Settings.stuckTimeoutSeconds;
            Settings.stuckTimeoutSeconds = 5;
            clearArea();
            goHome();
            // a closed box around the player: nothing can be reached on foot
            Kit.cmd(server, "fill -1 " + Y + " -1 1 " + (Y + 2) + " 1 minecraft:bedrock hollow");
            Kit.cmd(server, "tp @a 0.5 " + (Y + 0) + " 0.5");
            c.runOnClient(mc -> {
                MacroProgram p = Services.selected;
                // move the build far away so it has to walk
                Services.selected = new MacroProgram(p.name(), p.raw(), p.segments(),
                        List.of(new Placement(new BlockPos(20, Y, 20), Rotation.NONE)), 1);
            });
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            boolean stopped = Kit.waitUntil(c, 20 * 40, () -> !Kit.running());
            String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
            Settings.stuckTimeoutSeconds = keep;
            c.runOnClient(mc -> Services.selected = recorded);
            Kit.combo(c, InputConstants.KEY_X);
            clearArea();
            Checks.expect(stopped, "still running after 40 s in a closed box");
            Checks.expect(why != null && !why.isEmpty(), "stopped without saying why");
            Checks.LOG.info("[CHECK] G5 reason: {}", why);
        });
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "clear @a");
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
        Checks.check("G3", "pushed by water during a task: stops and says why (or seals it)", () -> {
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:iron_pickaxe");
            clearArea();
            goHome();
            PartF.closeContainer();
            MacroProgram loop = Progs.at("water test", new BlockPos(0, Y, 0), List.of(
                    Progs.place(1, 0, 2, "minecraft:stone"), Progs.breakAt(1, 0, 2, "minecraft:stone")));
            Kit.clearMessages(c);
            c.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                ((ActionExecutor) Services.executor).setLoop(true);
                Services.executor.start(mc, loop);
            });
            c.waitTicks(30);
            Checks.expect(Kit.running(), "the task did not start: " + Services.executor.lastStopReason());
            // water from the side, the way a bucket or a broken wall pushes you
            Kit.cmd(server, "setblock -1 " + Y + " 0 minecraft:water");
            Kit.waitUntil(c, 20 * 15, () -> !Kit.running());
            boolean stopped = !Kit.running();
            String why = Services.executor.lastStopReason();
            String water = Kit.block(server, new BlockPos(-1, Y, 0));
            c.runOnClient(mc -> {
                ((ActionExecutor) Services.executor).setLoop(false);
                if (Kit.running()) Services.executor.stop(mc, "test done");
            });
            Checks.LOG.info("[CHECK] G3 stopped={} reason='{}' water spot={}", stopped, why, water);
            clearArea();
            if (stopped) {
                Checks.expect(why != null && !why.isEmpty(), "stopped without saying why");
                Checks.expect(why.toLowerCase().contains("water") || why.toLowerCase().contains("push"),
                        "the reason does not say water/pushed: " + why);
            } else {
                // a small push: it walks back and keeps building, which is fine too
                double off = c.computeOnClient(mc -> Math.sqrt(mc.player.distanceToSqr(0.5, Y, 0.5)));
                Checks.expect(off < 8, "still running but " + String.format("%.1f", off) + " blocks away from the build");
            }
        });
        Checks.check("G3t", "recording pushed 5 blocks while it replays: walks back, builds the same blocks; pushed far: stops and says why", () -> {
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
            for (int round = 0; round < 2; round++) {
                boolean far = round == 1;
                clearArea();
                goHome();
                c.runOnClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(0);
                    ((ActionExecutor) Services.executor).setLoop(false);
                    Services.selected = recorded;
                });
                Kit.clearMessages(c);
                Kit.combo(c, InputConstants.KEY_S);
                boolean tl = Kit.waitUntil(c, 40, () -> Services.executor instanceof ActionExecutor ae && ae.isTimeline());
                Checks.expect(tl, "the recording did not play in timeline mode: " + Kit.messages(c));
                c.waitTicks(12); // past the short walk, into the clicks
                if (!far) {
                    Kit.cmd(server, "execute as @a at @s run tp @s ~5 ~ ~");
                } else {
                    // a strong, steady push (like a water stream): 1 block a tick for 14 ticks
                    for (int i = 0; i < 14 && Kit.running(); i++) {
                        Kit.cmd(server, "execute as @a at @s run tp @s ~1 ~ ~");
                        c.waitTick();
                    }
                }
                boolean done = Kit.waitUntil(c, 20 * 40, () -> !Kit.running());
                String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
                Checks.LOG.info("[CHECK] G3t {} push: stop reason='{}' messages: {}", far ? "far" : "small", why, Kit.messages(c));
                if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test done"));
                Checks.expect(done, "still running 40 s after the push");
                if (far) {
                    Checks.expect(why != null && (why.toLowerCase().contains("push") || why.toLowerCase().contains("off")),
                            "pushed 14 blocks away but the reason does not say so: " + why);
                } else {
                    checkBuilt(BlockPos.ZERO, " after a 5-block push (reason '" + why + "')");
                }
            }
            // leave the player as G3 did (survival, stone + pickaxe) for part H
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:iron_pickaxe");
            clearArea();
            goHome();
        });
    }

    /** Presses the n-th ON/OFF switch of the open screen (they show only ON/OFF, the name is drawn beside). */
    static void clickToggle(int n) {
        boolean ok = c.computeOnClient(mc -> {
            int seen = 0;
            for (var w : Kit.widgets(mc.gui.screen())) {
                if (w instanceof net.minecraft.client.gui.components.CycleButton<?> cb && seen++ == n) {
                    cb.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                    return true;
                }
            }
            return false;
        });
        Checks.expect(ok, "no ON/OFF switch #" + n + " on " + Kit.screenName(c));
        c.waitTicks(3);
    }
}
