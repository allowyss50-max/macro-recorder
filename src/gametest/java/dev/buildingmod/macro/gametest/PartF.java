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

/** TEST_GUIDE part F (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartF extends TestWorld {
    @Override
    void run() {
        // F8 loop from part B stays on (as it should for the player); these checks want single runs
        c.runOnClient(mc -> {
            MacroServices.playback.setLoop(false);
            ((ActionExecutor) Services.executor).setLoop(false);
        });
        PartF.closeContainer();
        BlockPos chest = new BlockPos(-4, Y, -4);
        Checks.check("F1", "Item sources: Held item, Add", () -> {
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            Kit.click(c, "✋ Held item");
            Kit.click(c, "✚ Add");
            Checks.expect(ItemSources.get("minecraft:stone") != null, "stone not added");
            c.takeScreenshot("feature-f1-sources");
            Kit.closeScreen(c);
        });
        Checks.check("F8", "type \"oak planks\" (with a space), Add: oak_planks; a typo is refused", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            Kit.type(c, 0, "Oak  planks ");
            Kit.click(c, "✚ Add");
            boolean added = ItemSources.get("minecraft:oak_planks") != null;
            Kit.type(c, 0, "cobblestne");
            Kit.click(c, "✚ Add");
            String msg = Kit.screenMessage(c);
            boolean typo = ItemSources.get("minecraft:cobblestne") != null;
            ItemSources.remove("minecraft:oak_planks");
            ItemSources.remove("minecraft:cobblestne");
            ItemSources.saveQuietly();
            Kit.closeScreen(c);
            Checks.expect(added, "oak planks not added as minecraft:oak_planks: " + ItemSources.all().stream().map(e -> e.itemId).toList());
            Checks.expect(!typo, "an item that does not exist (cobblestne) was added");
            Checks.expect(msg.contains("no item"), "no warning for the typo: \"" + msg + "\"");
        });
        Checks.check("F2", "Chest…: countdown, open a chest, saved", () -> {
            Kit.cmd(server, "setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
            Kit.cmd(server, "item replace block " + chest.getX() + " " + chest.getY() + " " + chest.getZ()
                    + " container.0 with minecraft:stone 64");
            Kit.cmd(server, "item replace block " + chest.getX() + " " + chest.getY() + " " + chest.getZ()
                    + " container.1 with minecraft:stone 64");
            goHome();
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            Kit.clearMessages(c);
            Kit.click(c, "Chest");
            c.waitTicks(70);
            // walk up to it: from the start spot the chest is out of reach (6.4 blocks)
            Kit.cmd(server, "tp @a -1.5 " + Y + " -1.5");
            c.waitTicks(5);
            c.getInput().lookAt(chest);
            c.waitTicks(2);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            boolean saved = Kit.waitUntil(c, 60, () -> {
                ItemSources.Entry e = ItemSources.get("minecraft:stone");
                return e != null && e.chests != null && !e.chests.isEmpty();
            });
            c.waitTicks(10);
            closeContainer();
            ItemSources.Entry se = ItemSources.get("minecraft:stone");
            saved |= se != null && se.chests != null && !se.chests.isEmpty();
            Checks.expect(saved, "chest not saved; messages: " + Kit.messages(c));
        });
        Checks.check("F11", "out of blocks halfway: gets more from the chest", () -> {
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 1");
            clearArea();
            Kit.cmd(server, "setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
            Kit.cmd(server, "item replace block " + chest.getX() + " " + chest.getY() + " " + chest.getZ()
                    + " container.0 with minecraft:stone 64");
            goHome();
            c.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Services.selected = recorded;
            });
            Kit.clearMessages(c);
            String why = runAndWait(recorded, 60);
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; messages: " + Kit.messages(c));
            checkBuilt(BlockPos.ZERO, " (survival with resupply)");
        });
        Checks.check("F12", "block only in the main inventory: moved to the hotbar", () -> {
            Kit.cmd(server, "clear @a");
            Kit.cmd(server, "item replace entity @a inventory.5 with minecraft:stone 64");
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            String why = runAndWait(recorded, 40);
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; messages: " + Kit.messages(c));
            checkBuilt(BlockPos.ZERO, " (from the main inventory)");
        });
        MacroProgram dirt = Progs.at("dirt test", new BlockPos(0, Y, 0), List.of(
                Progs.place(-1, 0, 2, "minecraft:dirt"), Progs.place(1, 0, 2, "minecraft:dirt")));
        Checks.check("F9", "Check materials shows Need/Have/Missing", () -> {
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            c.runOnClient(mc -> Services.selected = dirt);
            c.setScreen(() -> new dev.buildingmod.macro.ui.DryRunScreen(null));
            c.waitTicks(5);
            c.takeScreenshot("feature-f9-materials");
            Object rows = Kit.screenField(c, "rows");
            String r = String.valueOf(rows);
            Checks.expect(rows instanceof List<?> l && l.size() == 1, "rows: " + r);
            Checks.expect(r.contains("minecraft:dirt") && r.contains("needed=2") && r.contains("inInventory=0"), "rows: " + r);
        });
        Checks.check("F10", "items missing: Start warns first, Start anyway starts", () -> {
            Checks.expect(Kit.screenName(c).equals("DryRunScreen"), "not on Check materials: " + Kit.screenName(c));
            Kit.click(c, "▶ Start");
            Checks.expect(!Kit.running(), "started without a warning");
            Checks.expect(Kit.screenMessage(c).contains("missing"), "no warning: \"" + Kit.screenMessage(c) + "\"");
            Checks.expect(Kit.hasButton(c, "▶ Start anyway") || Kit.hasButton(c, "▶ Go anyway"), "no Start anyway: " + Kit.labels(c));
            Kit.click(c, "▶");
            boolean started = Kit.waitUntil(c, 20, Kit::running) || Kit.told(c, "dirt");
            Checks.expect(started, "Start anyway did not start; screen " + Kit.screenName(c) + "; messages: " + Kit.messages(c));
            c.runOnClient(mc -> {
                if (Kit.running()) Services.executor.stop(mc, "test");
                Services.selected = recorded;
            });
            c.waitTicks(5);
            closeContainer();
        });
        Checks.check("F6", "Shop…: /shop, take an item, close: saved", () -> {
            Kit.cmd(server, "gamemode creative @a");
            ItemSources.getOrCreate("minecraft:cobblestone");
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            Kit.clearMessages(c);
            int row = 0; // the Shop button of the cobblestone row (one per item, in list order)
            for (ItemSources.Entry it : ItemSources.all()) {
                if (it.itemId.equals("minecraft:cobblestone")) break;
                row++;
            }
            Kit.click(c, "Shop", row);
            c.waitTicks(70);
            c.runOnClient(mc -> mc.player.connection.sendCommand("shop"));
            boolean open = Kit.waitUntil(c, 100, () -> c.computeOnClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu));
            Checks.expect(open, "/shop did not open: " + Kit.screenName(c));
            clickSlot(TestServerCommands.SHOP_SLOT, 3);
            c.waitTicks(5);
            closeContainer();
            c.waitTicks(5);
            // finish showing: settings key (O) finishes a /shop source
            Kit.key(c, InputConstants.KEY_P);
            c.waitTicks(5);
            ItemSources.Entry e = ItemSources.get("minecraft:cobblestone");
            Kit.closeScreen(c);
            Checks.expect(e != null && e.shop != null && !e.shop.steps().isEmpty(),
                    "shop not saved; messages: " + Kit.messages(c));
        });
        Checks.check("F3", "two chests for one item, ★ makes the second the main one", () -> {
            ItemSources.addChest("minecraft:stone", new ItemSources.ChestSource("minecraft:overworld", 6, Y, -4, "Chest"));
            ItemSources.Entry e = ItemSources.get("minecraft:stone");
            Checks.expect(e != null && e.chests.size() >= 2, "second chest not added");
            ItemSources.ChestSource second = e.chests.get(1);
            c.setScreen(() -> new dev.buildingmod.macro.ui.ChestListScreen(null, "minecraft:stone"));
            c.waitTicks(5);
            c.takeScreenshot("feature-f3-two-chests");
            Kit.click(c, "★", 0); // the main chest has no ★ button, so #0 is the second row's
            ItemSources.Entry after = ItemSources.get("minecraft:stone");
            Checks.expect(after.chests.get(0).equals(second), "★ did not make it the main chest: " + after.chests);
            Kit.closeScreen(c);
            ItemSources.removeChest("minecraft:stone", 0); // keep the first chest (-4,-4) as the main one again
        });
        Checks.check("F5", "Move: open the chest at its new spot, same place in the list, Use: kept", () -> {
            ItemSources.Entry e = ItemSources.get("minecraft:stone");
            Checks.expect(e != null && !e.chests.isEmpty(), "no chest for stone from F2");
            ItemSources.ChestSource old = e.chests.get(0);
            ItemSources.ShopSource keepShop = e.shop;
            // a shop too, chosen as "Use: shop": moving the chest must not switch it back to the chest
            ItemSources.setShop("minecraft:stone", new ItemSources.ShopSource(List.of(ItemSources.ShopStep.command("shop")), 64));
            int n = e.chests.size();
            BlockPos moved = new BlockPos(-4, Y, 2);
            Kit.cmd(server, "setblock " + moved.getX() + " " + moved.getY() + " " + moved.getZ() + " minecraft:chest");
            goHome();
            c.setScreen(() -> new dev.buildingmod.macro.ui.ChestListScreen(null, "minecraft:stone"));
            c.waitTicks(5);
            Kit.clearMessages(c);
            Kit.click(c, "↔ Move", 0);
            c.waitTicks(70);
            Kit.cmd(server, "tp @a -1.5 " + Y + " 0.5");
            c.waitTicks(5);
            c.getInput().lookAt(moved);
            c.waitTicks(2);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            Kit.waitUntil(c, 40, () -> c.computeOnClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu));
            c.waitTicks(5);
            closeContainer();
            boolean back = Kit.waitUntil(c, 40, () -> Kit.screenName(c).equals("ChestListScreen"));
            String msg = Kit.screenMessage(c);
            ItemSources.Entry after = ItemSources.get("minecraft:stone");
            ItemSources.ChestSource first = after.chests.get(0);
            ItemSources.Kind use = after.activeKind();
            // put things back for the later checks: the chest at -4,-4 as the main one, no shop
            ItemSources.removeChest("minecraft:stone", 0);
            ItemSources.setChest("minecraft:stone", old);
            after.shop = keepShop;
            ItemSources.setActive("minecraft:stone", ItemSources.Kind.CHEST);
            ItemSources.saveQuietly();
            Kit.cmd(server, "setblock " + moved.getX() + " " + moved.getY() + " " + moved.getZ() + " minecraft:air");
            Kit.closeScreen(c);
            goHome();
            Checks.expect(back, "the chest list did not come back: " + Kit.screenName(c) + "; messages: " + Kit.messages(c));
            Checks.expect(first.x() == moved.getX() && first.z() == moved.getZ(), "main chest is at " + first + "; message: " + msg);
            Checks.expect(after.chests.size() == n, "chest count changed: " + after.chests);
            Checks.expect(msg.contains("moved"), "message: \"" + msg + "\"");
            Checks.expect(use == ItemSources.Kind.SHOP, "Use: switched to " + use + " after moving the chest");
        });
        Checks.check("F6b", "out of a block with the shop as source: buys it, pays, goes on", () -> {
            setUpShopMoney(100);
            ItemSources.Entry shop = ItemSources.get("minecraft:cobblestone");
            if (shop == null || shop.shop == null) { // F6 failed: set up the same purchase by hand
                ItemSources.setShop("minecraft:cobblestone", new ItemSources.ShopSource(List.of(
                        ItemSources.ShopStep.command("shop"),
                        ItemSources.ShopStep.click("Shop", TestServerCommands.SHOP_SLOT, 0, "QUICK_MOVE", "minecraft:cobblestone")), 64));
            }
            Settings.shopSpendLimit = 15;
            ItemSources.resetSpent();
            ItemSources.setActive("minecraft:cobblestone", ItemSources.Kind.SHOP);
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            runAndWait(Progs.at("shop test", new BlockPos(0, Y, 0), List.of(
                    Progs.place(-1, 0, 2, "minecraft:cobblestone"),
                    Progs.place(0, 0, 2, "minecraft:cobblestone"),
                    Progs.place(1, 0, 2, "minecraft:cobblestone"))), 60);
            int money = money();
            Checks.expect(Kit.block(server, new BlockPos(1, Y, 2)).equals("minecraft:cobblestone"),
                    "blocks not placed; messages: " + Kit.messages(c));
            Checks.expect(money == 100 - TestServerCommands.PRICE, "money " + money + " (expected one purchase)");
            Checks.expect(Math.abs(ItemSources.spent() - TestServerCommands.PRICE) < 0.01, "spent " + ItemSources.spent());
        });
        Checks.check("F7b", "/shop spend limit reached: stops and says why", () -> {
            Kit.cmd(server, "clear @a");
            clearArea();
            goHome();
            Kit.clearMessages(c);
            String why = runAndWait(Progs.at("shop limit", new BlockPos(0, Y, 0), List.of(
                    Progs.place(0, 0, 2, "minecraft:cobblestone"))), 30);
            Checks.expect(money() == 100 - TestServerCommands.PRICE, "bought again over the limit (money " + money() + ")");
            Checks.expect(why != null && why.toLowerCase().contains("limit"), "stop reason: " + why);
            Settings.shopSpendLimit = 0;
            Settings.balanceScoreboardHint = "";
            ItemSources.resetSpent();
            Kit.cmd(server, "scoreboard objectives setdisplay sidebar");
        });
        Checks.check("F7", "/shop limit 100 saves; Use: switches only with both a chest and a shop", () -> {
            double keepLimit = Settings.shopSpendLimit;
            ItemSources.Entry cob = ItemSources.get("minecraft:cobblestone");
            Checks.expect(cob != null && cob.shop != null, "cobblestone has no shop from F6");
            List<ItemSources.ChestSource> keepChests = new ArrayList<>(cob.chests);
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            int row = 0;
            for (ItemSources.Entry it : ItemSources.all()) {
                if (it.itemId.equals("minecraft:cobblestone")) break;
                row++;
            }
            ItemSources.Kind before = cob.activeKind();
            Kit.click(c, "Use:", row); // shop only: refuses
            String refused = Kit.screenMessage(c);
            ItemSources.Kind afterOne = ItemSources.get("minecraft:cobblestone").activeKind();
            ItemSources.addChest("minecraft:cobblestone", new ItemSources.ChestSource("minecraft:overworld", 8, Y, -8, "Chest"));
            ItemSources.setActive("minecraft:cobblestone", ItemSources.Kind.SHOP);
            c.setScreen(() -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            c.waitTicks(3);
            Kit.type(c, 1, "100"); // the /shop limit box
            Kit.click(c, "Use: shop", 0);
            ItemSources.Kind switched = ItemSources.get("minecraft:cobblestone").activeKind();
            Kit.click(c, "✔ Done");
            double limit = Settings.shopSpendLimit;
            ItemSources.Entry back = ItemSources.get("minecraft:cobblestone");
            back.chests.clear();
            back.chests.addAll(keepChests);
            back.chest = back.chests.isEmpty() ? null : back.chests.get(0);
            ItemSources.setActive("minecraft:cobblestone", ItemSources.Kind.SHOP);
            Settings.shopSpendLimit = keepLimit;
            ItemSources.saveQuietly();
            Kit.closeScreen(c);
            Checks.expect(before == ItemSources.Kind.SHOP && afterOne == ItemSources.Kind.SHOP,
                    "switched with only a shop: " + before + " -> " + afterOne);
            Checks.expect(refused.contains("needs both"), "no message when switching is not possible: \"" + refused + "\"");
            Checks.expect(switched == ItemSources.Kind.CHEST, "Use: did not switch to chest (" + switched + ")");
            Checks.expect(limit == 100, "limit not saved: " + limit);
        });
        Checks.check("F13", "worn pickaxe: swaps to another before it breaks", () -> {
            boolean keep = Settings.toolUpkeep;
            Settings.toolUpkeep = true;
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            clearArea();
            Kit.cmd(server, "fill -2 " + Y + " 2 2 " + Y + " 3 minecraft:stone");
            // iron pickaxe: 250 uses; 32 left, the safety floor is 10% (25) + 2, so it is worn after ~5 blocks
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:iron_pickaxe[damage=218]");
            Kit.cmd(server, "item replace entity @a inventory.0 with minecraft:iron_pickaxe");
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            List<dev.buildingmod.macro.api.action.MacroAction> breaks = new ArrayList<>();
            for (int z = 2; z <= 3; z++) for (int x = -2; x <= 2; x++) breaks.add(Progs.breakAt(x, 0, z, "minecraft:stone"));
            String why = runAndWait(Progs.at("tool test", new BlockPos(0, Y, 0), breaks), 90);
            Settings.toolUpkeep = keep;
            int picks = c.computeOnClient(mc -> mc.player.getInventory().countItem(net.minecraft.world.item.Items.IRON_PICKAXE));
            int left = 0;
            for (int z = 2; z <= 3; z++) for (int x = -2; x <= 2; x++) if (!Kit.block(server, new BlockPos(x, Y, z)).equals("minecraft:air")) left++;
            Checks.expect(picks == 2, "a pickaxe broke (" + picks + " left); messages: " + Kit.messages(c));
            Checks.expect(left == 0, left + " stone blocks not broken; stop reason: " + why);
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
        });
        Checks.check("F13b", "no pickaxe at all: stone is broken by hand, with a yellow note", () -> {
            boolean keep = Settings.toolUpkeep;
            Settings.toolUpkeep = true;
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            clearArea();
            Kit.cmd(server, "setblock 0 " + Y + " 2 minecraft:stone");
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.clearMessages(c);
            String why = runAndWait(Progs.at("hand test", new BlockPos(0, Y, 0),
                    List.of(Progs.breakAt(0, 0, 2, "minecraft:stone"))), 40);
            Settings.toolUpkeep = keep;
            Checks.expect(Kit.block(server, new BlockPos(0, Y, 2)).equals("minecraft:air"),
                    "stone not broken; stop reason: " + why + "; messages: " + Kit.messages(c));
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
            Checks.expect(Kit.told(c, "by hand"), "no note about breaking by hand; messages: " + Kit.messages(c));
        });
        Checks.check("F14", "auto-craft: out of planks, logs in the bag: crafts planks", () -> {
            boolean keep = Settings.autoCraft;
            Settings.autoCraft = true;
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "clear @a");
            clearArea();
            Kit.cmd(server, "setblock 3 " + Y + " -3 minecraft:crafting_table");
            Kit.cmd(server, "item replace entity @a inventory.3 with minecraft:oak_log 2");
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.clearMessages(c);
            String why = runAndWait(Progs.at("craft test", new BlockPos(0, Y, 0), List.of(
                    Progs.place(-1, 0, 2, "minecraft:oak_planks"),
                    Progs.place(0, 0, 2, "minecraft:oak_planks"),
                    Progs.place(1, 0, 2, "minecraft:oak_planks"))), 60);
            Settings.autoCraft = keep;
            Checks.expect(Kit.block(server, new BlockPos(1, Y, 2)).equals("minecraft:oak_planks"),
                    "planks not placed; stop reason: " + why + "; messages: " + Kit.messages(c));
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
        });
        clearArea();
        Kit.cmd(server, "clear @a");
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        Kit.cmd(server, "item replace entity @a hotbar.1 with minecraft:stick");
    }

    /** Starts the program with F7-like executor start and waits until it ends; returns the stop reason. */
    static String runAndWait(dev.buildingmod.macro.api.action.MacroProgram p, int seconds) {
        closeContainer();
        c.runOnClient(mc -> {
            ((ActionExecutor) Services.executor).setLoop(false);
            Services.selected = p;
            Services.executor.start(mc, p);
        });
        boolean done = Kit.waitUntil(c, 20 * seconds, () -> !Kit.running());
        String doing = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).activity());
        if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
        c.runOnClient(mc -> Services.selected = recorded);
        Checks.expect(done, "still running after " + seconds + " s; doing: " + doing + "; messages: " + Kit.messages(c));
        return c.computeOnClient(mc -> Services.executor.lastStopReason());
    }

    /** A "Money" sidebar like economy plugins show, and the balance hint pointing at it. */
    static void setUpShopMoney(int amount) {
        Kit.cmd(server, "scoreboard objectives add money dummy \"Money\"");
        Kit.cmd(server, "scoreboard players set @a money " + amount);
        Kit.cmd(server, "scoreboard objectives setdisplay sidebar money");
        Settings.balanceScoreboardHint = "money";
        c.waitTicks(5);
    }

    static int money() {
        return server.computeOnServer(s -> {
            var sb = s.getScoreboard();
            var o = sb.getObjective("money");
            var p = s.getPlayerList().getPlayers().get(0);
            var info = o == null ? null : sb.getPlayerScoreInfo(p, o);
            return info == null ? -1 : info.value();
        });
    }

    /** Closes the screen and the container behind it (setScreen(null) alone leaves the menu open on the server). */
    static void closeContainer() {
        c.runOnClient(mc -> {
            if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
            mc.gui.setScreen(null);
        });
        c.waitTicks(3);
    }
}
