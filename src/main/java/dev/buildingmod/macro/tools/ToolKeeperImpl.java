package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.ToolKeeper;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.tools.UpkeepPlanner.Options;
import dev.buildingmod.macro.tools.UpkeepPlanner.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * V6 tool upkeep. ensureTool picks the best usable tool for a block (moving it into the hotbar if
 * needed). With none usable it tries, in order: restock from the tool's item source, auto-craft,
 * mend with XP bottles, combine two worn copies at an anvil/grindstone. After a success it may get
 * one spare (item source first, else crafting; at most every 5 minutes per tool kind). tick() swaps away from a tool a couple of uses
 * before safety's ToolGuard would stop the task.
 */
public class ToolKeeperImpl implements ToolKeeper {
    static final int STATION_RADIUS = 16;
    static final int STATION_HEIGHT = 6;
    static final long SPARE_COOLDOWN = 20L * 60 * 5;
    static final int MAX_ATTEMPT_TICKS = 20 * 60 * 5;

    private String attemptBlock;
    private final Set<Step> failed = EnumSet.noneOf(Step.class);
    private SubTask sub;
    private Step subStep;
    private boolean subIsSpare;
    private ToolKind spareKind;
    private int swapWait;
    private int attemptTicks;
    private final Map<ToolKind, Long> lastSpareTry = new EnumMap<>(ToolKind.class);

    @Override
    public TaskStatus ensureTool(Minecraft mc, String blockId) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) return TaskStatus.failed("Not in a world");
        if (!Settings.toolUpkeep) {
            if (Services.inventory != null) Services.inventory.selectToolFor(mc, blockId);
            return TaskStatus.DONE;
        }
        if (attemptBlock == null || !attemptBlock.equals(blockId)) startAttempt(mc, blockId);
        if (++attemptTicks > MAX_ATTEMPT_TICKS) {
            String reason = "Tool upkeep: gave up getting a tool for " + blockId + " after 5 minutes";
            endAttempt(mc);
            return TaskStatus.failed(reason);
        }

        if (sub != null) {
            TaskStatus s = sub.tick(mc);
            if (s.state() == TaskStatus.State.RUNNING) return s;
            if (s.state() == TaskStatus.State.FAILED) {
                if (subIsSpare && subStep == Step.RESTOCK && spareKind != null) {
                    // spare from the item source failed: try crafting one instead
                    ToolKind k = spareKind;
                    sub = null;
                    subIsSpare = false;
                    BlockState st = ToolInv.state(attemptBlock);
                    String craftId = st == null ? null : craftCandidate(mc, st, k);
                    if (craftId != null) {
                        startSpare(mc, new CraftTask(craftId), Step.CRAFT, k, "Crafting a spare " + craftId);
                        return TaskStatus.RUNNING;
                    }
                } else if (subIsSpare) {
                    ToolInv.say(mc, "Could not get a spare tool: " + s.reason());
                } else {
                    failed.add(subStep);
                    ToolInv.say(mc, "§e" + s.reason());
                }
            }
            sub = null;
            subIsSpare = false;
            // fall through: re-evaluate and select the best tool now
        }
        if (swapWait > 0) {
            swapWait--;
            return TaskStatus.RUNNING;
        }

        BlockState state = ToolInv.state(blockId);
        if (state == null || state.isAir()) {
            endAttempt(mc);
            return TaskStatus.DONE;
        }
        if (p.getAbilities().instabuild) {
            // Creative: every block breaks at once with anything in hand, no tool needed.
            endAttempt(mc);
            return TaskStatus.DONE;
        }
        Inventory inv = p.getInventory();
        int best = ToolInv.bestSlot(inv, state);
        ToolKind kind = ToolInv.kindFor(state);

        String restockId = best >= 0 ? null : restockCandidate(inv, state, kind);
        String craftId = best >= 0 ? null : craftCandidate(mc, state, kind);
        int mendSlot = best >= 0 ? -1 : mendCandidate(inv, state);
        Station station = best >= 0 ? null : stationCandidate(mc, p, inv, state, kind);
        Options o = new Options(best >= 0, state.requiresCorrectToolForDrops() && kind != null,
                restockId != null, craftId != null, mendSlot >= 0, station != null);

        Step step = UpkeepPlanner.next(o, failed);
        switch (step) {
            case USE -> {
                if (best >= 9) {
                    // The client applies the swap at once: go on in this same tick (no pause in the run).
                    // Only if it did not land (a screen holds the menu, lag) wait and look again.
                    ItemStack tool = inv.getItem(best).copy();
                    int target = ToolInv.freeHotbarSlot(inv);
                    ToolInv.swapIntoHotbar(mc, best, target);
                    ToolInv.select(p, target);
                    if (!ItemStack.isSameItemSameComponents(inv.getItem(target), tool) || tool.isEmpty()) {
                        swapWait = 2;
                        return TaskStatus.RUNNING;
                    }
                    best = target;
                }
                ToolInv.select(p, best);
                if (kind != null && startSpareIfWanted(mc, inv, state, kind)) return TaskStatus.RUNNING;
                endAttempt(mc);
                return TaskStatus.DONE;
            }
            case NO_TOOL_NEEDED -> {
                // Don't wear down an almost broken tool on a block a hand can break.
                ItemStack held = inv.getItem(inv.getSelectedSlot());
                if (held.isDamageableItem() && !ToolInv.usable(held)) {
                    for (int h = 0; h < 9; h++) {
                        if (!inv.getItem(h).isDamageableItem()) {
                            ToolInv.select(p, h);
                            break;
                        }
                    }
                }
                endAttempt(mc);
                return TaskStatus.DONE;
            }
            case RESTOCK -> {
                return begin(Step.RESTOCK, new RestockTask(restockId), mc, "Restocking " + restockId);
            }
            case CRAFT -> {
                return begin(Step.CRAFT, new CraftTask(craftId), mc, "Crafting " + craftId);
            }
            case MEND -> {
                return begin(Step.MEND, new MendTask(mendSlot), mc, "Mending a worn tool with XP bottles");
            }
            case COMBINE -> {
                return begin(Step.COMBINE, new CombineTask(station.pos(), station.anvil(), station.itemId()), mc,
                        "Repairing " + station.itemId() + " at the " + (station.anvil() ? "anvil" : "grindstone"));
            }
            case FAIL -> {
                String name = kind != null ? kind.name().toLowerCase() : "tool";
                if (handBreakOk(inv, state)) {
                    // No such tool at all (not a worn one to protect): a hand gets soft blocks like stone
                    // out too, slowly and without the drop. Better than stopping the whole build.
                    selectHand(p, inv);
                    // once per block per run (not once per game session: a later build must say it too)
                    int run = dev.buildingmod.macro.api.Services.executor instanceof dev.buildingmod.macro.exec.ActionExecutor ae
                            ? ae.programsStarted() : 0;
                    if (!blockId.equals(handWarned) || run != handWarnedRun) {
                        handWarned = blockId;
                        handWarnedRun = run;
                        ToolInv.say(mc, "§eNo " + name + ": breaking " + blockId.replace("minecraft:", "")
                                + " by hand (slow, it drops nothing)");
                    }
                    endAttempt(mc);
                    return TaskStatus.DONE;
                }
                endAttempt(mc);
                return TaskStatus.failed("No usable " + name + " for " + blockId
                        + ": none left above " + Settings.minToolDurabilityPercent
                        + "%, and it could not be restocked, crafted or repaired");
            }
        }
        return TaskStatus.RUNNING;
    }

    /** Hardest block (destroy time) still broken by hand when no tool exists: stone 1.5, deepslate 3. */
    static final float HAND_MAX_HARDNESS = 3.0f;
    private String handWarned;
    private int handWarnedRun;

    /** True if the player has no tool that would help at all (worn or not) and the block is soft enough. */
    private static boolean handBreakOk(Inventory inv, BlockState state) {
        float hardness = state.getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
        if (hardness < 0 || hardness > HAND_MAX_HARDNESS) return false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (ToolInv.helps(inv.getItem(i), state)) return false; // a worn tool: don't use it, don't hide it
        }
        return true;
    }

    /** Selects a hotbar slot whose item doesn't wear down (empty first). */
    private static void selectHand(LocalPlayer p, Inventory inv) {
        int pick = -1;
        for (int h = 0; h < 9; h++) {
            ItemStack s = inv.getItem(h);
            if (s.isEmpty()) { pick = h; break; }
            if (pick < 0 && !s.isDamageableItem()) pick = h;
        }
        if (pick >= 0) ToolInv.select(p, pick);
    }

    @Override
    public void tick(Minecraft mc) {
        if (!Settings.toolUpkeep) return;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) return;
        if (sub != null) return; // ensureTool is busy with this
        boolean mining = mc.gameMode.isDestroying() || mc.options.keyAttack.isDown();
        if (!mining) return;
        Inventory inv = p.getInventory();
        ItemStack held = inv.getItem(inv.getSelectedSlot());
        if (!held.isDamageableItem() || ToolInv.usable(held)) return;
        if (!(mc.hitResult instanceof BlockHitResult bh) || mc.hitResult.getType() != HitResult.Type.BLOCK) return;
        BlockState state = mc.level.getBlockState(bh.getBlockPos());
        int best = ToolInv.bestSlot(inv, state);
        if (best < 0) return; // nothing better: safety's ToolGuard decides; ensureTool restocks next time
        if (best >= 9) {
            int target = ToolInv.freeHotbarSlot(inv);
            ToolInv.swapIntoHotbar(mc, best, target);
            ToolInv.select(p, target);
        } else {
            ToolInv.select(p, best);
        }
    }

    // ---------------------------------------------------------------- attempt bookkeeping

    private void startAttempt(Minecraft mc, String blockId) {
        endAttempt(mc);
        attemptBlock = blockId;
    }

    private void endAttempt(Minecraft mc) {
        if (sub != null) sub.cancel(mc);
        sub = null;
        subStep = null;
        subIsSpare = false;
        failed.clear();
        attemptBlock = null;
        attemptTicks = 0;
        swapWait = 0;
    }

    private TaskStatus begin(Step step, SubTask task, Minecraft mc, String message) {
        sub = task;
        subStep = step;
        subIsSpare = false;
        ToolInv.say(mc, message);
        return TaskStatus.RUNNING;
    }

    private boolean startSpareIfWanted(Minecraft mc, Inventory inv, BlockState state, ToolKind kind) {
        long now = mc.level.getGameTime();
        long last = lastSpareTry.getOrDefault(kind, Long.MIN_VALUE / 2);
        ItemStack held = inv.getItem(inv.getSelectedSlot());
        int heldPercent = held.isDamageableItem() ? Wear.percentLeft(held.getDamageValue(), held.getMaxDamage()) : 100;
        if (!UpkeepPlanner.wantSpare(ToolInv.countUsable(inv, state), true, now, last, SPARE_COOLDOWN, heldPercent)) {
            return false;
        }
        lastSpareTry.put(kind, now);
        // Same item as the tool in hand if it has a source, else any tier with a source; else craft.
        String restockId = restockCandidate(inv, state, kind);
        if (restockId != null) {
            startSpare(mc, new RestockTask(restockId), Step.RESTOCK, kind, "Getting a spare " + restockId);
            return true;
        }
        String craftId = craftCandidate(mc, state, kind);
        if (craftId == null) return false;
        startSpare(mc, new CraftTask(craftId), Step.CRAFT, kind, "Crafting a spare " + craftId);
        return true;
    }

    private void startSpare(Minecraft mc, SubTask task, Step step, ToolKind kind, String message) {
        sub = task;
        subStep = step;
        subIsSpare = true;
        spareKind = kind;
        ToolInv.say(mc, message);
    }

    // ---------------------------------------------------------------- candidates

    /** Best-tier tool with an item source set up. fetchMore gets more even when worn copies are carried. */
    private static String restockCandidate(Inventory inv, BlockState state, ToolKind kind) {
        if (kind == null || Services.inventory == null) return null;
        for (String id : kind.itemIds()) {
            ItemSources.Entry e = ItemSources.get(id);
            if (e == null || e.activeKind() == null) continue;
            if (!ToolInv.helps(ToolInv.stackOf(id), state)) continue;
            return id;
        }
        return null;
    }

    private static String craftCandidate(Minecraft mc, BlockState state, ToolKind kind) {
        if (kind == null || V3Services.crafter == null || !Settings.autoCraft) return null;
        for (String id : kind.itemIds()) {
            if (!ToolInv.helps(ToolInv.stackOf(id), state)) continue;
            if (V3Services.crafter.canCraft(mc, id, 1)) return id;
        }
        return null;
    }

    private static int mendCandidate(Inventory inv, BlockState state) {
        if (ToolInv.count(inv, ToolInv.XP_BOTTLE) <= 0) return -1;
        return ToolInv.wornMendingSlot(inv, state);
    }

    private record Station(BlockPos pos, boolean anvil, String itemId) {}

    /** Two copies of one tool + an anvil (needs levels) or a grindstone (unenchanted only) nearby. */
    private static Station stationCandidate(Minecraft mc, LocalPlayer p, Inventory inv, BlockState state, ToolKind kind) {
        if (kind == null) return null;
        for (String id : kind.itemIds()) {
            int copies = 0;
            boolean enchanted = false;
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || !s.isDamageableItem() || !ToolInv.id(s).equals(id)) continue;
                if (!ToolInv.helps(s, state)) continue;
                copies++;
                enchanted |= s.isEnchanted();
            }
            if (copies < 2) continue;
            boolean canAnvil = p.experienceLevel > 0 || p.getAbilities().instabuild;
            BlockPos anvil = canAnvil ? nearest(mc, p, true) : null;
            if (anvil != null) return new Station(anvil, true, id);
            if (!enchanted) {
                BlockPos grind = nearest(mc, p, false);
                if (grind != null) return new Station(grind, false, id);
            }
        }
        return null;
    }

    private static BlockPos nearest(Minecraft mc, LocalPlayer p, boolean anvil) {
        BlockPos me = p.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos q : BlockPos.betweenClosed(me.offset(-STATION_RADIUS, -STATION_HEIGHT, -STATION_RADIUS),
                me.offset(STATION_RADIUS, STATION_HEIGHT, STATION_RADIUS))) {
            BlockState s = mc.level.getBlockState(q);
            boolean match = anvil ? s.is(BlockTags.ANVIL) : s.is(Blocks.GRINDSTONE);
            if (!match) continue;
            double d = q.distSqr(me);
            if (d < bestD) {
                bestD = d;
                best = q.immutable();
            }
        }
        return best;
    }
}
