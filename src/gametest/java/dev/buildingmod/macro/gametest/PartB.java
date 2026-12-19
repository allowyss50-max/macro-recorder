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

/** TEST_GUIDE part B (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartB extends TestWorld {
    @Override
    void run() {
        Checks.check("B1", "P+R starts recording, badge shows REC", () -> {
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "not recording after P+R");
            c.waitTicks(25);
            c.takeScreenshot("feature-b1-recording");
        });
        Checks.check("B2", "walk, place 5 blocks, break 2, P+R saves", () -> {
            c.getInput().holdKeyFor(o -> o.keyLeft, 6);
            c.waitTicks(4);
            BlockPos feet = c.computeOnClient(mc -> mc.player.blockPosition());
            placed.clear();
            broken.clear();
            for (int dx = -2; dx <= 2; dx++) {
                BlockPos ground = new BlockPos(feet.getX() + dx, Y - 1, feet.getZ() + 2);
                aimAtTop(ground);
                c.waitTicks(2);
                c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
                c.waitTicks(6);
                placed.add(ground.above());
            }
            for (int i : new int[]{1, 3}) {
                c.getInput().lookAt(placed.get(i));
                c.waitTicks(2);
                c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
                c.waitTicks(8);
                broken.add(placed.get(i));
            }
            int stone = 0;
            for (BlockPos p : placed) if (Kit.block(server, p).equals("minecraft:stone")) stone++;
            // Playback must give exactly what is in the world now, wherever the mouse really hit: compare against that.
            List<BlockPos> stones = server.computeOnServer(sv -> {
                List<BlockPos> out = new ArrayList<>();
                for (BlockPos q : BlockPos.betweenClosed(-6, Y, -3, 6, Y + 2, 6)) {
                    if (sv.overworld().getBlockState(q).is(net.minecraft.world.level.block.Blocks.STONE)) out.add(q.immutable());
                }
                return out;
            });
            List<BlockPos> gone = new ArrayList<>(placed);
            gone.removeAll(stones);
            placed.clear();
            placed.addAll(stones);
            placed.addAll(gone);
            broken.clear();
            broken.addAll(gone);
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(!c.computeOnClient(mc -> MacroServices.capture.isRecording()), "still recording after P+R");
            Checks.expect(Kit.told(c, "saved"), "no 'saved' message: " + Kit.messages(c));
            recorded = c.computeOnClient(mc -> Services.selected);
            Checks.expect(recorded != null, "no program made from the recording");
            int places = Kit.count(recorded, a -> a instanceof MacroAction.PlaceBlock);
            int breaks = Kit.count(recorded, a -> a instanceof MacroAction.BreakBlock);
            Checks.expect(places >= 3, "program has " + places + " block placements (expected 5, or 3 after clean-up)");
            Checks.expect(breaks + places >= 5, "program has " + places + " places and " + breaks + " breaks");
            Checks.expect(stone == 3, "in the world where aimed while recording: " + stone + " stone of 3 (placing/breaking by mouse failed)");
        });
        Checks.check("B3", "P+S plays it back and builds the same blocks", () -> {
            Checks.expect(recorded != null, "nothing recorded in B2");
            clearArea();
            goHome();
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "executor did not start: " + Kit.messages(c));
            c.waitTicks(15);
            c.takeScreenshot("feature-b3-playing");
            boolean done = Kit.waitUntil(c, 20 * 40, () -> !Kit.running());
            Checks.expect(done, "still running after 40 s");
            try {
                checkBuilt(BlockPos.ZERO, "");
            } catch (AssertionError e) {
                StringBuilder steps = new StringBuilder();
                for (var seg : recorded.segments()) {
                    steps.append("[part ").append(seg.index()).append(" from ").append(seg.recordedOrigin().toShortString()).append("] ");
                    for (MacroAction a : seg.actions()) steps.append(a).append("; ");
                }
                throw new AssertionError(e.getMessage() + " || placed " + placed + " broken " + broken + " || steps: " + steps);
            }
        });
        Checks.check("B5", "P+L loop: keeps repeating", () -> {
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_L);
            Checks.expect(Kit.told(c, "loop on"), "no 'Loop ON' message: " + Kit.messages(c));
            clearArea();
            goHome();
            Kit.combo(c, InputConstants.KEY_S);
            boolean second = Kit.waitUntil(c, 20 * 45, () -> Services.executor instanceof ActionExecutor ae
                    && ae.isRunning() && ae.repetition() >= 2);
            Checks.expect(second, "did not start a 2nd round");
        });
        Checks.check("B6", "P+Space pauses and continues", () -> {
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "not running");
            Kit.combo(c, InputConstants.KEY_SPACE);
            Checks.expect(c.computeOnClient(mc -> Services.executor.isPaused()), "not paused after P+Space");
            c.waitTicks(5);
            c.takeScreenshot("feature-b6-paused");
            Kit.combo(c, InputConstants.KEY_SPACE);
            Checks.expect(!c.computeOnClient(mc -> Services.executor.isPaused()), "still paused after 2nd P+Space");
        });
        Checks.check("B7", "P+X stops everything", () -> {
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(!c.computeOnClient(mc -> Kit.running()), "still running after P+X");
            Checks.expect(Kit.told(c, "stopped"), "no 'Stopped' message: " + Kit.messages(c));
            Kit.combo(c, InputConstants.KEY_L); // loop off again
        });
        Checks.check("B4", "P+S while playing stops it and lets go of the keys", () -> {
            clearArea();
            goHome();
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start");
            c.waitTicks(10);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(!c.computeOnClient(mc -> Kit.running()), "still running");
            c.waitTicks(3);
            String held = c.computeOnClient(mc -> {
                StringBuilder sb = new StringBuilder();
                for (KeyMapping k : new KeyMapping[]{mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft,
                        mc.options.keyRight, mc.options.keyJump, mc.options.keyAttack, mc.options.keyUse, mc.options.keyShift}) {
                    if (k.isDown()) sb.append(k.getName()).append(' ');
                }
                return sb.toString();
            });
            Checks.expect(held.isEmpty(), "keys still held: " + held);
        });
        Checks.check("B8", "P+S while recording says to stop recording first", () -> {
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(!c.computeOnClient(mc -> Kit.running()), "started playing while recording");
            Checks.expect(Kit.told(c, "recording"), "no message: " + Kit.messages(c));
            c.runOnClient(mc -> MacroServices.capture.cancel());
        });
        Checks.check("B9", "P+R twice right away: empty, nothing saved", () -> {
            MacroProgram before = c.computeOnClient(mc -> Services.selected);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R);
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(Kit.told(c, "empty"), "no 'empty' message: " + Kit.messages(c));
            Checks.expect(c.computeOnClient(mc -> Services.selected) == before, "the empty recording replaced the selected one");
        });
        Checks.check("B11", "playback pauses while a screen is open", () -> {
            clearArea();
            goHome();
            c.runOnClient(mc -> Services.selected = recorded);
            Kit.combo(c, InputConstants.KEY_S);
            c.waitTicks(5);
            c.setScreen(() -> new InventoryScreen(Minecraft().player));
            c.waitTicks(3);
            long a = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).elapsedTicks());
            c.waitTicks(20);
            long b = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).elapsedTicks());
            Kit.closeScreen(c);
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(b - a <= 2, "kept working while the inventory was open (" + (b - a) + " ticks)");
        });
        Checks.check("B10", "played 10 blocks away: walks back by itself, then builds in the same place", () -> {
            Checks.expect(recorded != null, "nothing recorded in B2");
            clearArea();
            Kit.cmd(server, "tp @a 10.5 " + Y + " 0.5 90 20"); // 10 blocks east, looking another way
            c.waitTicks(5);
            c.runOnClient(mc -> Services.selected = recorded);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start: " + Kit.messages(c));
            boolean done = Kit.waitUntil(c, 20 * 60, () -> !Kit.running());
            if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
            Checks.expect(done, "still running after 60 s; messages: " + Kit.messages(c));
            checkBuilt(BlockPos.ZERO, " (started 10 blocks away)");
        });
        Checks.check("B13", "the last recording is still there after a restart (read back from disk)", () -> {
            Checks.expect(recorded != null, "nothing recorded in B2");
            var latest = c.computeOnClient(mc -> {
                try {
                    return MacroServices.store.loadLatest().orElse(null);
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
            Checks.expect(latest != null, "no recording on disk");
            Checks.expect(latest.ticks() == recorded.raw().ticks(), "latest on disk has " + latest.ticks()
                    + " ticks, recorded " + recorded.raw().ticks());
            MacroProgram again = c.computeOnClient(mc -> Services.extractor.programFor(latest));
            int places = Kit.count(again, a -> a instanceof MacroAction.PlaceBlock);
            Checks.expect(places == Kit.count(recorded, a -> a instanceof MacroAction.PlaceBlock),
                    "after reload " + places + " placements (events not saved with the recording?)");
        });
        Checks.check("B12", "chest clicks are recorded and happen again", this::chestClicks);
        c.runOnClient(mc -> Services.selected = recorded);
    }

    /** Looks at the middle of the block's top face (its centre can be hidden behind the next block). */
    static void aimAtTop(BlockPos b) {
        float[] aim = c.computeOnClient(mc -> {
            net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
            double dx = b.getX() + 0.5 - eye.x, dy = b.getY() + 1.0 - eye.y, dz = b.getZ() + 0.5 - eye.z;
            return new float[]{(float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0),
                    (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)))};
        });
        c.getInput().lookAt(aim[0], aim[1]);
    }

    private static final BlockPos CHEST = new BlockPos(2, Y, 2);

    private static void fillChest() {
        Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:air");
        Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ()
                + " minecraft:chest{Items:[{Slot:0b,id:\"minecraft:dirt\",count:16}]}");
        Kit.cmd(server, "clear @a minecraft:dirt");
    }

    private static int dirtInChest() {
        return server.computeOnServer(s -> s.overworld().getBlockEntity(CHEST) instanceof net.minecraft.world.Container ch
                ? ch.countItem(net.minecraft.world.item.Items.DIRT) : -1);
    }

    private static int dirtOnPlayer() {
        return server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getInventory()
                .countItem(net.minecraft.world.item.Items.DIRT));
    }

    private void chestClicks() {
        clearArea();
        goHome();
        fillChest();
        c.waitTicks(5);
        Kit.clearMessages(c);
        Kit.combo(c, InputConstants.KEY_R);
        c.getInput().lookAt(CHEST);
        c.waitTicks(3);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        Checks.expect(Kit.waitUntil(c, 40, () -> Kit.screenName(c).contains("Container")),
                "chest did not open while recording: " + Kit.screenName(c));
        c.waitTicks(5);
        clickSlot(0, 3); // shift-click the dirt into the inventory
        c.waitTicks(5);
        Kit.key(c, InputConstants.KEY_ESCAPE);
        c.waitTicks(5);
        Kit.combo(c, InputConstants.KEY_R);
        Checks.expect(dirtInChest() == 0 && dirtOnPlayer() == 16, "the click itself did not move the dirt: chest "
                + dirtInChest() + ", player " + dirtOnPlayer());
        MacroProgram chest = c.computeOnClient(mc -> Services.selected);
        int clicks = Kit.count(chest, a -> a instanceof MacroAction.GuiClick);
        int uses = Kit.count(chest, a -> a instanceof MacroAction.UseOnBlock);
        try {
            Checks.expect(clicks >= 1 && uses >= 1, "program has " + uses + " chest opens and " + clicks + " clicks");
            fillChest();
            goHome();
            c.waitTicks(5);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start: " + Kit.messages(c));
            Checks.expect(Kit.waitUntil(c, 20 * 30, () -> !Kit.running()), "still running after 30 s");
            c.takeScreenshot("feature-b12-after-chest");
            Kit.closeScreen(c);
            Checks.expect(dirtInChest() == 0 && dirtOnPlayer() == 16, "after playback: chest " + dirtInChest()
                    + " dirt, player " + dirtOnPlayer() + "; messages: " + Kit.messages(c));
        } finally {
            // Keep the library as Part C expects it (only the B2 recording).
            c.runOnClient(mc -> {
                try {
                    if (chest != null && chest != recorded) Services.library.delete(chest.name());
                } catch (java.io.IOException ignored) {
                }
            });
            Kit.cmd(server, "setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:air");
            Kit.cmd(server, "clear @a minecraft:dirt");
        }
    }
}
