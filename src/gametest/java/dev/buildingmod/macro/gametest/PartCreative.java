package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.exec.ActionExecutor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * TEST_GUIDE part CR: in creative mode every block comes straight from the creative inventory: no chest,
 * no /shop, no screen, no waiting.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartCreative extends TestWorld {
    private static final String[] BLOCKS = {"minecraft:oak_planks", "minecraft:glass", "minecraft:white_wool",
            "minecraft:bricks", "minecraft:oak_log", "minecraft:stone"};

    /** What happened during a run, watched every tick. */
    private static final class Watch {
        int ticks;
        boolean screenOpened;
        boolean containerOpened;
        boolean fetching;
        double maxDistance;
        String activity = "";
    }

    @Override
    void run() {
        PartF.closeContainer();
        // A chest set up as the stone source (like a survival player has): creative must not walk to it.
        BlockPos chest = new BlockPos(-6, Y, -6);
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
        ItemSources.addChest("minecraft:stone", new ItemSources.ChestSource("minecraft:overworld",
                chest.getX(), chest.getY(), chest.getZ(), "Chest"));
        ItemSources.setActive("minecraft:stone", ItemSources.Kind.CHEST);
        try {
            checks();
            timeline();
        } finally {
            ItemSources.Entry e = ItemSources.get("minecraft:stone");
            if (e != null && e.chests != null) {
                for (int i = e.chests.size() - 1; i >= 0; i--) {
                    ItemSources.ChestSource cs = e.chests.get(i);
                    if (cs.x() == chest.getX() && cs.y() == chest.getY() && cs.z() == chest.getZ()) ItemSources.removeChest("minecraft:stone", i);
                }
            }
            Kit.cmd(server, "setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:air");
            clearArea();
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            c.waitTicks(5);
        }
    }

    private void checks() {
        Checks.check("CR1", "creative, empty inventory: 6 kinds of blocks placed, no chest, no screen, no waiting", () -> {
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.clearMessages(c);
            MacroProgram p = row("creative build", 2);
            Watch w = run(p, 30);
            String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; messages: " + Kit.messages(c));
            expectRow(2);
            Checks.expect(!w.screenOpened, "a screen opened during the build");
            Checks.expect(!w.containerOpened, "a chest/container opened during the build");
            Checks.expect(!w.fetching, "it went fetching (" + w.activity + ")");
            Checks.expect(w.maxDistance < 4, "walked away " + String.format("%.1f", w.maxDistance) + " blocks (to the chest?)");
            Checks.expect(!Kit.told(c, "Missing"), "the start warned about missing blocks: " + Kit.messages(c));
            int stone = c.computeOnClient(mc -> mc.player.getInventory().countItem(Items.STONE));
            Checks.expect(stone > 0, "no stone in the inventory after the build");
        });

        Checks.check("CR2", "creative, hotbar full of tools: the tools are kept, the block still comes", () -> {
            Kit.cmd(server, "clear @a");
            for (int i = 0; i < 9; i++) {
                Kit.cmd(server, "item replace entity @a hotbar." + i
                        + " with minecraft:diamond_pickaxe[custom_name='\"Pick " + i + "\"']");
            }
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            c.waitTicks(5);
            Watch w = run(Progs.at("creative glass", new BlockPos(0, Y, 0), List.of(
                    Progs.place(-1, 0, 2, "minecraft:glass"),
                    Progs.place(0, 0, 2, "minecraft:glass"),
                    Progs.place(1, 0, 2, "minecraft:glass"))), 20);
            int picks = c.computeOnClient(mc -> mc.player.getInventory().countItem(Items.DIAMOND_PICKAXE));
            int serverPicks = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getInventory()
                    .countItem(Items.DIAMOND_PICKAXE));
            for (int x = -1; x <= 1; x++) {
                String got = Kit.block(server, new BlockPos(x, Y, 2));
                Checks.expect(got.equals("minecraft:glass"), "glass not placed at x=" + x + ": " + got
                        + "; messages: " + Kit.messages(c));
            }
            Checks.expect(picks == 9 && serverPicks == 9, "pickaxes lost: client " + picks + ", server " + serverPicks);
            Checks.expect(!w.containerOpened && !w.screenOpened, "a screen opened");
        });

        Checks.check("CR3", "creative: client and server inventories agree (no ghost items)", () -> {
            c.waitTicks(5);
            String client = c.computeOnClient(mc -> dump(mc.player.getInventory()));
            String srv = server.computeOnServer(s -> dump(s.getPlayerList().getPlayers().get(0).getInventory()));
            Checks.expect(client.equals(srv), "client " + client + " vs server " + srv);
        });

        Checks.check("CR4", "creative: Check materials has nothing missing, ▶ Start builds at once", () -> {
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            MacroProgram p = row("creative check", 3);
            c.runOnClient(mc -> {
                ((ActionExecutor) Services.executor).setLoop(false);
                Services.selected = p;
            });
            c.setScreen(() -> new dev.buildingmod.macro.ui.DryRunScreen(null));
            c.waitTicks(5);
            c.takeScreenshot("feature-cr4-creative-materials");
            Kit.click(c, "▶ Start");
            Checks.expect(c.computeOnClient(mc -> Kit.running() || Services.executor.lastStopReason() != null),
                    "Start did not start (asked to confirm missing items?): " + Kit.labels(c));
            Kit.closeScreen(c);
            Kit.waitUntil(c, 20 * 30, () -> !Kit.running());
            c.runOnClient(mc -> Services.selected = recorded);
            expectRow(3);
        });

        Checks.check("CR5", "creative: tool upkeep 'get more' gives a new tool at once", () -> {
            Kit.cmd(server, "clear @a");
            c.waitTicks(3);
            TaskStatus s = c.computeOnClient(mc -> Services.inventory.fetchMore(mc, "minecraft:iron_pickaxe", 1));
            c.waitTicks(3);
            int client = c.computeOnClient(mc -> mc.player.getInventory().countItem(Items.IRON_PICKAXE));
            int srv = server.computeOnServer(x -> x.getPlayerList().getPlayers().get(0).getInventory().countItem(Items.IRON_PICKAXE));
            Checks.expect(s.state() == TaskStatus.State.DONE, "fetchMore: " + s);
            Checks.expect(client == 1 && srv == 1, "pickaxes: client " + client + ", server " + srv);
        });

        Checks.check("CR6", "survival again: the creative shortcut is off (no free blocks)", () -> {
            Kit.cmd(server, "gamemode survival @a");
            c.waitTicks(5);
            boolean active = c.computeOnClient(dev.buildingmod.macro.inventory.CreativeSupply::active);
            Kit.cmd(server, "gamemode creative @a");
            c.waitTicks(5);
            boolean back = c.computeOnClient(dev.buildingmod.macro.inventory.CreativeSupply::active);
            Checks.expect(!active, "CreativeSupply thinks survival is creative");
            Checks.expect(back, "CreativeSupply does not see creative mode");
        });
    }

    /** Timeline replay of a fresh recording in creative with an empty hotbar: the block comes back by itself. */
    private void timeline() {
        Checks.check("CR7", "creative replay of a recording with an empty hotbar: the recorded block is placed", () -> {
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            Kit.cmd(server, "item replace entity @a hotbar.4 with minecraft:glass 64");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            c.waitTicks(5);
            BlockPos ground = new BlockPos(0, Y - 1, 2);
            BlockPos spot = ground.above();
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "not recording after P+R");
            c.waitTicks(4);
            PartB.aimAtTop(ground);
            c.waitTicks(3);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            c.waitTicks(8);
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(Kit.block(server, spot).equals("minecraft:glass"), "recording did not place the glass: "
                    + Kit.block(server, spot));
            Recording rec = c.computeOnClient(mc -> {
                try {
                    return MacroServices.store.loadLatest().orElse(null);
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
            MacroProgram made = c.computeOnClient(mc -> Services.selected);
            try {
                Checks.expect(rec != null, "the recording was not saved");
                // Same spot and view, but the hotbar is empty now.
                Kit.cmd(server, "setblock " + spot.getX() + " " + spot.getY() + " " + spot.getZ() + " minecraft:air");
                Kit.cmd(server, "clear @a");
                goHome();
                c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                c.waitTicks(5);
                boolean[] screen = {false};
                c.runOnClient(mc -> MacroServices.playback.start(mc, rec, false));
                boolean done = Kit.waitUntil(c, 20 * 15, () -> c.computeOnClient(mc -> {
                    if (mc.gui.screen() != null || mc.player.containerMenu != mc.player.inventoryMenu) screen[0] = true;
                    return !MacroServices.playback.isPlaying();
                }));
                if (!done) c.runOnClient(mc -> MacroServices.playback.stop(mc));
                c.waitTicks(5);
                Checks.expect(done, "replay still running after 15 s");
                Checks.expect(Kit.block(server, spot).equals("minecraft:glass"), "replay did not place the glass: "
                        + Kit.block(server, spot) + "; messages: " + Kit.messages(c));
                Checks.expect(!screen[0], "a screen opened during the replay");
            } finally {
                c.runOnClient(mc -> {
                    try {
                        if (made != null && made != recorded) Services.library.delete(made.name());
                    } catch (java.io.IOException ignored) {
                    }
                    Services.selected = recorded;
                });
            }
        });
    }

    /** Six blocks in a row at z (relative to 0,Y,0), one of each kind. */
    private static MacroProgram row(String name, int z) {
        List<MacroAction> actions = new ArrayList<>();
        for (int i = 0; i < BLOCKS.length; i++) actions.add(Progs.place(i - 3, 0, z, BLOCKS[i]));
        return Progs.at(name, new BlockPos(0, Y, 0), actions);
    }

    private static void expectRow(int z) {
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < BLOCKS.length; i++) {
            String got = Kit.block(server, new BlockPos(i - 3, Y, z));
            if (!got.equals(BLOCKS[i])) bad.append(i - 3).append("=").append(got).append(" ");
        }
        Checks.expect(bad.isEmpty(), "not placed (x=block): " + bad + "; messages: " + Kit.messages(c));
    }

    /** Starts the program and watches every tick until it ends. */
    private static Watch run(MacroProgram p, int seconds) {
        PartF.closeContainer();
        Watch w = new Watch();
        c.runOnClient(mc -> {
            ((ActionExecutor) Services.executor).setLoop(false);
            Services.selected = p;
            Services.executor.start(mc, p);
        });
        boolean done = Kit.waitUntil(c, 20 * seconds, () -> c.computeOnClient(mc -> {
            w.ticks++;
            if (mc.gui.screen() != null) w.screenOpened = true;
            if (mc.player.containerMenu != mc.player.inventoryMenu) w.containerOpened = true;
            String a = ((ActionExecutor) Services.executor).activity();
            if (a.startsWith("Getting")) {
                w.fetching = true;
                w.activity = a;
            }
            w.maxDistance = Math.max(w.maxDistance, mc.player.position().distanceTo(
                    new net.minecraft.world.phys.Vec3(0.5, Y, 0.5)));
            return !Kit.running();
        }));
        if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
        c.runOnClient(mc -> Services.selected = recorded);
        Checks.expect(done, "still running after " + seconds + " s");
        return w;
    }

    private static String dump(net.minecraft.world.entity.player.Inventory inv) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 36; i++) {
            var s = inv.getItem(i);
            if (!s.isEmpty()) b.append(i).append(':').append(s.getItem()).append('x').append(s.getCount()).append(' ');
        }
        return b.toString();
    }
}
