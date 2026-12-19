package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.modules.InventoryManager;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/** W7: puts the needed item in the hand, refilling from the inventory, chests or /shop. */
public final class InventoryModule implements InventoryManager {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/inventory");

    private final ChestMemory memory = new ChestMemory();
    /** Last price paid per item on /shop (balance drop), this game session. */
    private final Map<String, Double> prices = new HashMap<>();
    private ResupplyTask task;
    private int swapWait;
    /**
     * Game time at which an inventory slot (0..35) was emptied by us: a hotbar slot handed out holding only
     * 1 item (the next click uses it up), or the main-inventory slot a refill was swapped out of. For a few
     * ticks after that the slot can't be trusted: a late server update about the time before our click can
     * show the item there again although it is gone ("phantom"), and placing with it (or swapping it in)
     * makes the server refuse the click. So such a slot is neither used nor refilled for those ticks.
     */
    private final long[] usedUpAt = new long[36];
    {
        java.util.Arrays.fill(usedUpAt, -100);
    }
    private static final int PHANTOM_TICKS = 10;
    private static final String UNSURE = "#unsure";

    InventoryModule() {}

    ChestMemory memory() { return memory; }

    double lastPrice(String itemId) {
        return prices.getOrDefault(itemId, Double.NaN);
    }

    void rememberPrice(String itemId, double price) {
        if (price > 0) prices.put(itemId, price);
    }

    @Override
    public TaskStatus ensureSelected(Minecraft mc, String itemId, int needed) {
        if (mc.player == null) return TaskStatus.failed("Not in a world");
        if (itemId == null || itemId.isEmpty() || itemId.equals("minecraft:air")) return TaskStatus.DONE;
        itemId = itemFor(itemId);

        if (task != null && (!task.itemId.equals(itemId) || task.fetchMore)) cancel(mc);
        if (task != null) {
            TaskStatus s = task.tick(mc);
            if (s.state() == TaskStatus.State.RUNNING) return s;
            task = null;
            if (s.state() == TaskStatus.State.FAILED) {
                InvUtil.say(mc, "§c" + s.reason());
                return s;
            }
            // DONE: fall through and put it in the hand
        }

        Inventory inv = mc.player.getInventory();
        long now = mc.level == null ? 0 : mc.level.getGameTime();
        String[] ids = InvUtil.ids(inv);
        boolean[] unsure = new boolean[36];
        boolean elsewhere = false; // the item is somewhere we can trust
        for (int i = 0; i < 36; i++) {
            if (now >= usedUpAt[i] && now - usedUpAt[i] <= PHANTOM_TICKS) unsure[i] = true;
            else if (itemId.equals(ids[i])) elsewhere = true;
        }
        if (elsewhere) for (int i = 0; i < 36; i++) if (unsure[i]) ids[i] = i < 9 ? UNSURE : "";
        HotbarPlanner.Plan plan = HotbarPlanner.plan(ids, inv.getSelectedSlot(), itemId,
                i -> unsure[i] || InvUtil.isProtected(inv.getItem(i)));
        switch (plan.kind()) {
            case ALREADY_SELECTED -> {
                swapWait = 0;
                return handed(inv, inv.getSelectedSlot(), itemId, now);
            }
            case SELECT -> {
                InvUtil.select(mc, plan.hotbarSlot());
                return handed(inv, plan.hotbarSlot(), itemId, now);
            }
            case SWAP -> {
                // The client applies the swap click at once (the server confirms later), so the item is in
                // the hand in this same tick and the run goes on without a pause. Only if the client did not
                // move it (a screen holds the menu, server lag) wait a couple of ticks before trying again.
                if (swapWait > 0) {
                    swapWait--;
                    return TaskStatus.RUNNING;
                }
                if (InvUtil.swapAndSelect(mc, plan.from(), plan.hotbarSlot(), itemId)) {
                    swapWait = 0;
                    if (plan.from() >= 9 && inv.getItem(plan.from()).isEmpty()) usedUpAt[plan.from()] = now;
                    return handed(inv, plan.hotbarSlot(), itemId, now);
                }
                swapWait = 2;
                return TaskStatus.RUNNING;
            }
            case NOT_FOUND -> {
                // Creative: take it from the creative inventory right away (no chest, shop or screen).
                if (CreativeSupply.giveToHotbar(mc, itemId)) {
                    swapWait = 0;
                    return TaskStatus.DONE;
                }
                // completely out: resupply (chest / shop), then come back here
                task = new ResupplyTask(this, itemId, needed);
                return TaskStatus.RUNNING;
            }
        }
        return TaskStatus.RUNNING;
    }

    /** DONE, remembering when the hand holds the last one of its stack (see {@link #usedUpAt}). */
    private TaskStatus handed(Inventory inv, int slot, String itemId, long now) {
        if (slot >= 0 && slot < 9 && inv.getItem(slot).getCount() == 1) usedUpAt[slot] = now;
        return TaskStatus.DONE;
    }

    @Override
    public TaskStatus fetchMore(Minecraft mc, String itemId, int count) {
        if (mc.player == null) return TaskStatus.failed("Not in a world");
        if (itemId == null || itemId.isEmpty() || count <= 0) return TaskStatus.DONE;
        itemId = itemFor(itemId);
        if (task == null && CreativeSupply.giveMore(mc, itemId, count)) return TaskStatus.DONE;
        if (task != null && (!task.itemId.equals(itemId) || !task.fetchMore)) cancel(mc);
        if (task == null) task = new ResupplyTask(this, itemId, count, true);
        TaskStatus s = task.tick(mc);
        if (s.state() != TaskStatus.State.RUNNING) task = null;
        if (s.state() == TaskStatus.State.FAILED) InvUtil.say(mc, "§c" + s.reason());
        return s;
    }

    /** v4: a server drill (breaks 3x3x3 / 5x5x5): only the drill picker may hold one. */
    private static boolean isAreaTool(ItemStack s) {
        var p = dev.buildingmod.macro.api.v4.V4Services.breakTools;
        try {
            return p != null && p.isAreaTool(s);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public void selectToolFor(Minecraft mc, String blockId) {
        if (mc.player == null || mc.level == null) return;
        BlockState state = null;
        if (mc.hitResult instanceof BlockHitResult bh && mc.hitResult.getType() == HitResult.Type.BLOCK) {
            BlockState at = mc.level.getBlockState(bh.getBlockPos());
            if (blockId == null || blockId.isEmpty() || blockId.equals("*")
                    || BuiltInRegistries.BLOCK.getKey(at.getBlock()).toString().equals(BlockIds.baseId(blockId))) state = at;
        }
        if (state == null && blockId != null && !blockId.isEmpty() && !blockId.equals("*")) {
            Identifier id = Identifier.tryParse(BlockIds.baseId(blockId));
            if (id == null) return;
            Block b = BuiltInRegistries.BLOCK.getValue(id);
            state = b.defaultBlockState();
        }
        if (state == null) return;

        Inventory inv = mc.player.getInventory();
        float[] speeds = new float[36];
        boolean[] drops = new boolean[36];
        boolean[] usable = new boolean[36];
        boolean needsTool = state.requiresCorrectToolForDrops();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            speeds[i] = s.getDestroySpeed(state);
            drops[i] = needsTool && s.isCorrectToolForDrops(state);
            usable[i] = durabilityOk(s) && !isAreaTool(s); // v4: never a drill for normal mining
        }
        int best = HotbarPlanner.bestTool(speeds, drops, usable);
        if (best < 0) return;
        if (best < 9) {
            InvUtil.select(mc, best);
        } else {
            int target = HotbarPlanner.targetHotbarSlot(InvUtil.ids(inv), inv.getSelectedSlot(),
                    i -> InvUtil.isProtected(inv.getItem(i)));
            InvUtil.swapAndSelect(mc, best, target, InvUtil.id(inv.getItem(best)));
        }
    }

    /**
     * Item id for an id that may be a block id with state props ("minecraft:oak_stairs[facing=north]")
     * or a block whose item has another name (wall_torch -> torch, redstone_wire -> redstone).
     */
    static String itemFor(String id) {
        String base = BlockIds.baseId(id);
        Identifier key = Identifier.tryParse(base);
        if (key == null || BuiltInRegistries.ITEM.containsKey(key)) return base;
        if (BuiltInRegistries.BLOCK.containsKey(key)) {
            Item item = BuiltInRegistries.BLOCK.getValue(key).asItem();
            if (item != Items.AIR) return BuiltInRegistries.ITEM.getKey(item).toString();
        }
        return base;
    }

    private static boolean durabilityOk(ItemStack s) {
        if (!s.isDamageableItem() || s.getMaxDamage() <= 0) return true;
        int left = s.getMaxDamage() - s.getDamageValue();
        return left * 100 >= Settings.minToolDurabilityPercent * s.getMaxDamage() && left > 1;
    }

    @Override
    public int count(Minecraft mc, String itemId) {
        if (mc.player == null || itemId == null) return 0;
        return InvUtil.count(mc.player.getInventory(), itemFor(itemId));
    }

    /** Stop any running resupply (task stopped, world left). */
    void cancel(Minecraft mc) {
        if (task != null) task.cancel(mc);
        task = null;
        swapWait = 0;
    }

    boolean busy() {
        return task != null;
    }

    void status(String msg) {
        Minecraft mc = Minecraft.getInstance();
        InvUtil.say(mc, msg);
        LOG.info(msg);
    }

    void log(String msg, Throwable t) {
        LOG.warn(msg, t);
    }
}
