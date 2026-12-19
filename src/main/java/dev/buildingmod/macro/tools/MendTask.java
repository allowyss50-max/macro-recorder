package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Repairs a Mending tool with bottles o' enchanting: moves the tool to the offhand (Mending repairs held
 * items), throws bottles at our feet until it is back above {@link UpkeepPlanner#MEND_TARGET_PERCENT}
 * or the bottles run out, then swaps the tool back to where it was.
 */
final class MendTask implements SubTask {
    private enum Phase { SWAP_IN, THROW, COLLECT, SWAP_BACK }

    private static final int THROW_EVERY = 4;
    private static final int COLLECT_TICKS = 40;
    private static final int MAX_TICKS = 20 * 60;

    private final int toolSlot;
    private Phase phase = Phase.SWAP_IN;
    private boolean swapped;
    private int wait;
    private int ticks;
    private float savedPitch;
    private int savedSelected = -1;

    MendTask(int toolSlot) {
        this.toolSlot = toolSlot;
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return TaskStatus.failed("Not in a world");
        if (++ticks > MAX_TICKS) {
            cancel(mc);
            return TaskStatus.failed("Mending took too long");
        }
        if (wait > 0) {
            wait--;
            return TaskStatus.RUNNING;
        }
        Inventory inv = p.getInventory();
        switch (phase) {
            case SWAP_IN -> {
                savedPitch = p.getXRot();
                savedSelected = inv.getSelectedSlot();
                ToolInv.swapWithOffhand(mc, toolSlot);
                swapped = true;
                phase = Phase.THROW;
                wait = 2;
            }
            case THROW -> {
                ItemStack tool = p.getOffhandItem();
                int bottles = ToolInv.count(inv, ToolInv.XP_BOTTLE);
                int pct = tool.isDamageableItem() ? Wear.percentLeft(tool.getDamageValue(), tool.getMaxDamage()) : 100;
                if (UpkeepPlanner.mendDone(pct, bottles)) {
                    phase = Phase.COLLECT;
                    wait = COLLECT_TICKS;
                    return TaskStatus.RUNNING;
                }
                int slot = ToolInv.find(inv, ToolInv.XP_BOTTLE);
                if (slot >= 9) {
                    ToolInv.swapIntoHotbar(mc, slot, ToolInv.freeHotbarSlot(inv));
                    wait = 2;
                    return TaskStatus.RUNNING;
                }
                ToolInv.select(p, slot);
                p.setXRot(90f); // straight down: the orbs land on us
                if (ticks % THROW_EVERY == 0) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            }
            case COLLECT -> phase = Phase.SWAP_BACK;
            case SWAP_BACK -> {
                restore(mc);
                ItemStack tool = inv.getItem(toolSlot);
                if (ToolInv.usable(tool)) return TaskStatus.DONE;
                return TaskStatus.failed("Out of XP bottles before " + tool.getHoverName().getString() + " was repaired");
            }
        }
        return TaskStatus.RUNNING;
    }

    private void restore(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (swapped) ToolInv.swapWithOffhand(mc, toolSlot);
        swapped = false;
        p.setXRot(savedPitch);
        ToolInv.select(p, savedSelected);
    }

    @Override
    public void cancel(Minecraft mc) {
        restore(mc);
    }
}
