package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.V3Services;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

import java.util.*;

/**
 * Gets an item the player has completely run out of, then walks back to where it started.
 * Order: the configured chest (if that is the active source), containers known to hold the item,
 * never-opened containers within render distance (nearest first), then /shop if that is the active
 * source. Fails with a reason when nothing works; the executor then stops the task.
 */
final class ResupplyTask {
    private static final int MAX_CHESTS = 24;
    private static final int OPEN_TIMEOUT = 60;
    private static final int SETTLE_TICKS = 4;
    private static final int VERIFY_TIMEOUT = 60;

    private enum Phase { PICK, TRAVEL, OPEN, TAKE, SHOP_RUN, SHOP_VERIFY, SHOP_SETTLE, CRAFT, RETURN, DONE }
    private static final int SETTLE_AFTER_BUY = 20;

    final String itemId;
    private final int needed;
    private final InventoryModule module;
    private final ItemSources.Entry source;
    private final ItemSources.Kind kind;
    private final Set<String> visited = new HashSet<>();
    private Phase phase = Phase.PICK;
    private BlockPos origin;
    private String originDim;
    private String chestKey;
    private StepRunner runner;
    private int timer;
    private int clicksLeft;
    private boolean shopTried;
    private boolean craftTried;
    private String failReason = "";
    private int countBefore;
    private double balanceBefore;
    private int bought;

    /** Mode of this task: true = fetchMore (get `needed` more than we have), false = refill when out. */
    final boolean fetchMore;
    /** Count of the item we want to reach before going back. */
    private int target = -1;

    ResupplyTask(InventoryModule module, String itemId, int needed) {
        this(module, itemId, needed, false);
    }

    ResupplyTask(InventoryModule module, String itemId, int needed, boolean fetchMore) {
        this.module = module;
        this.itemId = itemId;
        this.needed = Math.max(1, needed);
        this.fetchMore = fetchMore;
        this.source = ItemSources.get(itemId);
        this.kind = source == null ? null : source.activeKind();
    }

    TaskStatus tick(Minecraft mc) {
        if (mc.player == null) return TaskStatus.failed("Not in a world");
        if (origin == null) {
            origin = mc.player.blockPosition();
            originDim = Containers.dimension(mc);
            // refill: any amount will do (the executor asks again when it runs out); fetchMore: that many more
            target = fetchMore ? module.count(mc, itemId) + needed : 1;
        }
        return switch (phase) {
            case PICK -> pick(mc);
            case TRAVEL -> travel(mc);
            case OPEN -> open(mc);
            case TAKE -> take(mc);
            case SHOP_RUN -> shopRun(mc);
            case SHOP_VERIFY -> shopVerify(mc);
            case SHOP_SETTLE -> shopSettle(mc);
            case CRAFT -> craft(mc);
            case RETURN -> back(mc);
            case DONE -> TaskStatus.DONE;
        };
    }

    // ---- choose the next place to get the item from ----

    private TaskStatus pick(Minecraft mc) {
        if (module.count(mc, itemId) >= target) return startReturn(mc);
        String dim = Containers.dimension(mc);
        // every staging chest set up for this item (same dimension), nearest first
        List<String> preferred = new ArrayList<>();
        if (kind == ItemSources.Kind.CHEST && source.chests != null) {
            BlockPos me = mc.player.blockPosition();
            List<ItemSources.ChestSource> list = new ArrayList<>(source.chests);
            list.removeIf(c -> c == null || !dim.equals(c.dimension()));
            list.sort(Comparator.comparingDouble(c -> me.distSqr(new BlockPos(c.x(), c.y(), c.z()))));
            for (ItemSources.ChestSource c : list) preferred.add(ChestMemory.key(dim, c.x(), c.y(), c.z()));
        }
        if (visited.size() < MAX_CHESTS) {
            List<String> candidates = new ArrayList<>();
            for (BlockPos p : Containers.scan(mc)) candidates.add(Containers.key(mc, p));
            List<String> order = new ArrayList<>(module.memory().order(candidates, preferred, itemId, visited));
            if (shopActive()) {
                // the player chose to buy it: only check chests we already know have it, don't tour unknown ones
                order.removeIf(k -> module.memory().countOf(k, itemId) == null);
            }
            if (!order.isEmpty()) {
                chestKey = order.get(0);
                visited.add(chestKey);
                BlockPos target = Containers.posOf(chestKey);
                module.status("Getting " + short_(itemId) + " from chest at " + StepRunner.fmt(target));
                runner = new StepRunner(route(mc, target), 2.5);
                phase = Phase.TRAVEL;
                return TaskStatus.RUNNING;
            }
        }
        if (shopActive() && !shopTried) {
            return startShop(mc);
        }
        return outOfOptions(mc, reasonOut());
    }

    /** Last resort before failing: craft it (Settings.autoCraft, V5). */
    private TaskStatus outOfOptions(Minecraft mc, String reason) {
        if (Settings.autoCraft && V3Services.crafter != null && !craftTried) {
            craftTried = true;
            failReason = reason;
            module.status("Out of " + short_(itemId) + ", trying to craft it");
            phase = Phase.CRAFT;
            return TaskStatus.RUNNING;
        }
        return TaskStatus.failed(reason);
    }

    private TaskStatus craft(Minecraft mc) {
        TaskStatus s = V3Services.crafter.craft(mc, itemId, Math.max(1, target - module.count(mc, itemId)));
        if (s.state() == TaskStatus.State.RUNNING) return s;
        if (s.state() == TaskStatus.State.FAILED) return TaskStatus.failed(failReason + "; " + s.reason());
        module.status("Crafted " + short_(itemId));
        return startReturn(mc);
    }

    private boolean shopActive() {
        return kind == ItemSources.Kind.SHOP && source.shop.steps() != null && !source.shop.steps().isEmpty();
    }

    private String reasonOut() {
        String what = (fetchMore ? "Can't get more " : "Out of ") + short_(itemId) + ": ";
        if (shopActive() && shopTried) return what + "the shop did not sell it";
        if (visited.isEmpty()) return what + "no chest in range and no source set up";
        return what + "no chest in range has any (" + visited.size() + " checked)"
                + (kind == null ? ", and no source set up" : "");
    }

    private List<MacroAction> route(Minecraft mc, BlockPos target) {
        if (Services.routes != null) {
            try {
                List<MacroAction> plan = Services.routes.plan(mc, target);
                if (plan != null && !plan.isEmpty()) return plan;
            } catch (RuntimeException e) {
                module.log("Route planner failed, walking instead", e);
            }
        }
        return List.of(new MacroAction.MoveTo(0, target));
    }

    // ---- chest ----

    private TaskStatus travel(Minecraft mc) {
        TaskStatus s = runner.tick(mc);
        if (s.state() == TaskStatus.State.FAILED) {
            // that chest is out of reach: try the next one
            module.status(s.reason() + ", trying the next chest");
            phase = Phase.PICK;
            return TaskStatus.RUNNING;
        }
        if (s.state() == TaskStatus.State.DONE) {
            Containers.open(mc, Containers.posOf(chestKey));
            timer = 0;
            phase = Phase.OPEN;
        }
        return TaskStatus.RUNNING;
    }

    private TaskStatus open(Minecraft mc) {
        AbstractContainerMenu menu = Containers.openMenu(mc);
        timer++;
        if (menu == null) {
            if (timer % 20 == 0) Containers.open(mc, Containers.posOf(chestKey)); // retry the click
            if (timer > OPEN_TIMEOUT) {
                module.memory().forget(chestKey);
                phase = Phase.PICK;
            }
            return TaskStatus.RUNNING;
        }
        if (timer < SETTLE_TICKS) return TaskStatus.RUNNING; // contents arrive right after the screen
        module.memory().put(chestKey, Containers.contents(mc, menu));
        int free = InvUtil.freeSlots(mc.player.getInventory());
        if (free == 0) {
            Containers.close(mc);
            return TaskStatus.failed("Inventory is full, can't take " + short_(itemId));
        }
        // one stack per free slot, keeping one slot free for pickups; at least enough for `needed`
        clicksLeft = Math.max(free - 1, Math.min(free, (needed + 63) / 64));
        countBefore = module.count(mc, itemId);
        timer = 0;
        phase = Phase.TAKE;
        return TaskStatus.RUNNING;
    }

    private TaskStatus take(Minecraft mc) {
        AbstractContainerMenu menu = Containers.openMenu(mc);
        if (menu == null) { // closed by someone else
            phase = Phase.PICK;
            return TaskStatus.RUNNING;
        }
        // One shift-click per tick: the client moves the stack at once, so the next look at the menu
        // already sees it (was every 2nd tick: a long refill stood still twice as long).
        ++timer;
        Slot slot = Containers.firstWith(mc, menu, itemId);
        boolean enough = fetchMore && module.count(mc, itemId) >= target;
        if (slot == null || clicksLeft <= 0 || enough) {
            module.memory().put(chestKey, Containers.contents(mc, menu));
            Containers.close(mc);
            int got = module.count(mc, itemId) - countBefore;
            if (got > 0) module.status("Took " + got + " " + short_(itemId));
            phase = Phase.PICK; // PICK returns home when we have some now, else tries the next chest
            return TaskStatus.RUNNING;
        }
        Containers.click(mc, menu, slot.index, 0, ContainerInput.QUICK_MOVE);
        clicksLeft--;
        return TaskStatus.RUNNING;
    }

    // ---- shop ----

    private TaskStatus startShop(Minecraft mc) {
        shopTried = true;
        ItemSources.ShopSource shop = source.shop;
        balanceBefore = Balance.read(mc);
        double price = module.lastPrice(itemId);
        String stop = ShopBudget.check(ItemSources.spent(), Settings.shopSpendLimit, price, balanceBefore);
        if (stop != null) return outOfOptions(mc, "Can't buy " + short_(itemId) + ": " + stop);
        List<MacroAction> steps = new ArrayList<>();
        for (ItemSources.ShopStep st : shop.steps()) {
            if ("COMMAND".equals(st.type())) steps.add(new MacroAction.Command(0, st.command(), false));
            else steps.add(new MacroAction.GuiClick(0, st.title(), st.slot(), st.button(), st.clickType(), st.itemId()));
        }
        countBefore = module.count(mc, itemId);
        module.status("Buying " + shop.quantity() + " " + short_(itemId) + " from the shop");
        runner = new StepRunner(steps, 1.0);
        phase = Phase.SHOP_RUN;
        return TaskStatus.RUNNING;
    }

    private TaskStatus shopRun(Minecraft mc) {
        TaskStatus s = runner.tick(mc);
        if (s.state() == TaskStatus.State.FAILED) {
            Containers.close(mc);
            return outOfOptions(mc, "Buying " + short_(itemId) + " failed: " + s.reason());
        }
        if (s.state() == TaskStatus.State.DONE) {
            timer = 0;
            phase = Phase.SHOP_VERIFY;
        }
        return TaskStatus.RUNNING;
    }

    private TaskStatus shopVerify(Minecraft mc) {
        timer++;
        // Some shops hand the stack over on the mouse cursor (the click picks it up): count that too,
        // closing the menu puts it in the inventory.
        int got = module.count(mc, itemId) + carried(mc) - countBefore;
        double bal = Balance.read(mc);
        boolean balanceMoved = !Double.isNaN(balanceBefore) && !Double.isNaN(bal) && bal < balanceBefore - 1e-9;
        boolean balanceKnown = !Double.isNaN(balanceBefore) && !Double.isNaN(bal);
        // wait for the items and (when readable) the balance to update
        if (timer < VERIFY_TIMEOUT && (got <= 0 || (balanceKnown && !balanceMoved))) return TaskStatus.RUNNING;
        boolean onCursor = carried(mc) > 0;
        Containers.close(mc);
        double known = module.lastPrice(itemId);
        double cost = balanceMoved ? balanceBefore - bal : (Double.isNaN(known) ? 0 : known);
        if (balanceMoved) module.rememberPrice(itemId, cost);
        if (cost > 0 && (got > 0 || balanceMoved)) ItemSources.addSpent(cost);
        if (got <= 0) {
            return outOfOptions(mc, "Bought nothing: " + short_(itemId)
                    + " is sold out or you can't afford it (balance " + Balance.describe(bal) + ")");
        }
        module.status(String.format(Locale.ROOT, "Bought %d %s for %.2f (spent %.2f of %.2f)",
                got, short_(itemId), cost, ItemSources.spent(), Settings.shopSpendLimit));
        bought = got;
        if (onCursor) { // closing the menu puts the cursor stack in the inventory: wait for that to show
            timer = 0;
            phase = Phase.SHOP_SETTLE;
            return TaskStatus.RUNNING;
        }
        return afterPurchase(mc);
    }

    private TaskStatus shopSettle(Minecraft mc) {
        if (module.count(mc, itemId) < countBefore + bought && ++timer <= SETTLE_AFTER_BUY) return TaskStatus.RUNNING;
        return afterPurchase(mc);
    }

    private TaskStatus afterPurchase(Minecraft mc) {
        if (countBefore + bought >= target) return startReturn(mc);
        // still short (fetchMore of several): buy again, bounded by the spend limit and the stock
        shopTried = false;
        phase = Phase.PICK;
        return TaskStatus.RUNNING;
    }

    private int carried(Minecraft mc) {
        if (mc.player == null) return 0;
        net.minecraft.world.item.ItemStack c = mc.player.containerMenu.getCarried();
        return !c.isEmpty() && InvUtil.id(c).equals(itemId) ? c.getCount() : 0;
    }

    // ---- way back ----

    private TaskStatus startReturn(Minecraft mc) {
        Containers.close(mc);
        if (origin == null || !Containers.dimension(mc).equals(originDim)
                || mc.player.blockPosition().distSqr(origin) <= 2) {
            phase = Phase.DONE;
            return TaskStatus.DONE;
        }
        runner = new StepRunner(route(mc, origin), 1.0);
        phase = Phase.RETURN;
        return TaskStatus.RUNNING;
    }

    private TaskStatus back(Minecraft mc) {
        TaskStatus s = runner.tick(mc);
        if (s.state() == TaskStatus.State.RUNNING) return s;
        phase = Phase.DONE;
        // could not get back: the executor's own drift handling walks the rest
        return TaskStatus.DONE;
    }

    void cancel(Minecraft mc) {
        if (runner != null) runner.cancel();
        if (phase == Phase.OPEN || phase == Phase.TAKE || phase == Phase.SHOP_RUN || phase == Phase.SHOP_VERIFY) {
            Containers.close(mc);
        }
    }

    static String short_(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }
}
