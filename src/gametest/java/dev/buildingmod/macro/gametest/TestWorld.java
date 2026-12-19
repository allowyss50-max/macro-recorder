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

/** Shared world and helpers for the feature test parts (A–H). Each part is its own file. */
@SuppressWarnings("UnstableApiUsage")
abstract class TestWorld {
    static final int Y = -60; // superflat: feet level on top of the grass

    static ClientGameTestContext c;
    static TestServerContext server;
    /** The 5 spots the recording in B2 placed a block on, and the 2 it broke again. */
    static final List<BlockPos> placed = new ArrayList<>();
    static final List<BlockPos> broken = new ArrayList<>();
    /** The program made from the B2 recording; later parts use it. */
    static MacroProgram recorded;

    abstract void run();

    static void setUpArea() {
        Kit.cmd(server, "gamerule doMobSpawning false");
        Kit.cmd(server, "gamerule doDaylightCycle false");
        Kit.cmd(server, "time set day");
        Kit.cmd(server, "gamemode creative @a");
        clearArea();
        goHome();
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        c.waitTicks(10);
    }

    static void clearArea() {
        Kit.cmd(server, "fill -24 " + Y + " -24 24 " + (Y + 12) + " 24 minecraft:air");
        Kit.cmd(server, "kill @e[type=item]");
    }

    /** Stand at 0.5 Y 0.5 looking south (+z) and a bit down. */
    static void goHome() {
        Kit.cmd(server, "tp @a 0.5 " + Y + " 0.5 0 35");
        c.waitTicks(5);
    }

    /** All placed-and-kept spots (moved by offset) are stone, broken ones are air. */
    static void checkBuilt(BlockPos offset, String rotateNote) {
        StringBuilder bad = new StringBuilder();
        for (BlockPos p : placed) {
            BlockPos w = p.offset(offset);
            String want = broken.contains(p) ? "minecraft:air" : "minecraft:stone";
            String got = Kit.block(server, w);
            if (!got.equals(want)) bad.append(w.toShortString()).append("=").append(got).append(" (want ").append(want).append(") ");
        }
        Checks.expect(bad.isEmpty(), "wrong blocks" + rotateNote + ": " + bad + "; messages: " + Kit.messages(c));
    }

    static BlockPos origin() {
        return c.computeOnClient(mc -> PreviewLayout.placementFor(Services.selected, 0).origin());
    }

    /** Clicks a container slot with the real mouse (shift-click when button = 3). */
    static void clickSlot(int slot, int mode) {
        double[] at = c.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            if (!(s instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> cs)) return null;
            var sl = cs.getMenu().slots.get(slot);
            int left = (s.width - 176) / 2;
            int rows = cs.getMenu().slots.size() / 9 - 4;
            int top = (s.height - (114 + rows * 18)) / 2;
            double scale = mc.getWindow().getScreenWidth() / (double) s.width;
            return new double[]{(left + sl.x + 8) * scale, (top + sl.y + 8) * scale};
        });
        Checks.expect(at != null, "no container open");
        c.getInput().setCursorPos(at[0], at[1]);
        c.waitTicks(2);
        if (mode == 3) c.getInput().holdShift();
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        if (mode == 3) c.getInput().releaseShift();
        c.waitTicks(3);
    }

    static boolean noZombies(net.minecraft.server.MinecraftServer s) {
        for (net.minecraft.world.entity.Entity e : s.overworld().getAllEntities()) {
            if (e.isAlive() && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("zombie")) return false;
        }
        return true;
    }

    static net.minecraft.client.Minecraft Minecraft() {
        return net.minecraft.client.Minecraft.getInstance();
    }
}
