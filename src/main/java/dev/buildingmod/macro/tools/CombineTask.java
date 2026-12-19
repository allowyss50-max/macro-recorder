package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Repairs by combining two of the same worn tool at an anvil (keeps enchantments, costs levels) or a
 * grindstone (free, only used for unenchanted tools because it strips enchantments).
 * Walks to the station with the navigator, opens it, shift-clicks both tools in, takes the result.
 */
final class CombineTask implements SubTask {
    private enum Phase { GO, OPEN, FILL_A, FILL_B, TAKE, CLOSE }

    private static final double REACH = 4.0;
    private static final int MAX_TICKS = 20 * 90;

    private final BlockPos station;
    private final boolean anvil;
    private final String itemId;
    private Phase phase = Phase.GO;
    private int wait;
    private int ticks;
    private int phaseTicks;
    private boolean navigating;
    private String failure;

    CombineTask(BlockPos station, boolean anvil, String itemId) {
        this.station = station;
        this.anvil = anvil;
        this.itemId = itemId;
    }

    @Override
    public TaskStatus tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return TaskStatus.failed("Not in a world");
        if (++ticks > MAX_TICKS) return fail(mc, "Repair at the " + stationName() + " took too long");
        if (wait > 0) {
            wait--;
            return TaskStatus.RUNNING;
        }
        phaseTicks++;
        switch (phase) {
            case GO -> {
                if (p.getEyePosition().distanceTo(Vec3.atCenterOf(station)) <= REACH) {
                    if (navigating && Services.navigator != null) Services.navigator.cancel();
                    navigating = false;
                    next(Phase.OPEN);
                    return TaskStatus.RUNNING;
                }
                if (Services.navigator == null) return fail(mc, "The " + stationName() + " is out of reach");
                if (!navigating) {
                    Services.navigator.goTo(station, 3.0);
                    navigating = true;
                }
                TaskStatus s = Services.navigator.tick(mc);
                if (s.state() == TaskStatus.State.FAILED) return fail(mc, "Can't reach the " + stationName() + ": " + s.reason());
            }
            case OPEN -> {
                if (menu(p) != null) {
                    next(Phase.FILL_A);
                    return TaskStatus.RUNNING;
                }
                if (phaseTicks == 1 || phaseTicks % 20 == 0) use(mc, p);
                if (phaseTicks > 60) return fail(mc, "The " + stationName() + " did not open");
            }
            case FILL_A, FILL_B -> {
                AbstractContainerMenu m = menu(p);
                if (m == null) return fail(mc, "The " + stationName() + " closed");
                int slot = mostWorn(p.getInventory());
                if (slot < 0) return fail(mc, "Lost track of the tools to combine");
                mc.gameMode.handleContainerInput(m.containerId, Wear.stationMenuSlot(slot), 0, ContainerInput.QUICK_MOVE, p);
                next(phase == Phase.FILL_A ? Phase.FILL_B : Phase.TAKE);
                wait = 3;
            }
            case TAKE -> {
                AbstractContainerMenu m = menu(p);
                if (m == null) return fail(mc, "The " + stationName() + " closed");
                ItemStack result = m.getSlot(2).getItem();
                if (result.isEmpty()) {
                    if (phaseTicks > 20) return fail(mc, "The " + stationName() + " gave no result");
                    return TaskStatus.RUNNING;
                }
                if (m instanceof AnvilMenu am && !p.getAbilities().instabuild && am.getCost() > p.experienceLevel) {
                    return fail(mc, "Repair needs " + am.getCost() + " levels, you have " + p.experienceLevel);
                }
                mc.gameMode.handleContainerInput(m.containerId, 2, 0, ContainerInput.QUICK_MOVE, p);
                next(Phase.CLOSE);
                wait = 3;
            }
            case CLOSE -> {
                p.closeContainer();
                return TaskStatus.DONE;
            }
        }
        return TaskStatus.RUNNING;
    }

    private String stationName() {
        return anvil ? "anvil" : "grindstone";
    }

    private void next(Phase p) {
        phase = p;
        phaseTicks = 0;
    }

    private AbstractContainerMenu menu(LocalPlayer p) {
        AbstractContainerMenu m = p.containerMenu;
        if (anvil ? m instanceof AnvilMenu : m instanceof GrindstoneMenu) return m;
        return null;
    }

    private void use(Minecraft mc, LocalPlayer p) {
        Vec3 c = Vec3.atCenterOf(station);
        Vec3 eye = p.getEyePosition();
        double dx = c.x - eye.x, dy = c.y - eye.y, dz = c.z - eye.z;
        p.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        Vec3 hit = c.add(0, 0.5, 0);
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, Direction.UP, station, false));
    }

    /** Most damaged copy of the tool still in the inventory. */
    private int mostWorn(Inventory inv) {
        int best = -1;
        int bestDamage = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !ToolInv.id(s).equals(itemId)) continue;
            if (s.getDamageValue() > bestDamage) {
                bestDamage = s.getDamageValue();
                best = i;
            }
        }
        return best;
    }

    private TaskStatus fail(Minecraft mc, String reason) {
        failure = reason;
        cancel(mc);
        return TaskStatus.failed(reason);
    }

    @Override
    public void cancel(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (navigating && Services.navigator != null) Services.navigator.cancel();
        navigating = false;
        if (p == null || mc.gameMode == null) return;
        AbstractContainerMenu m = menu(p);
        if (m != null) {
            // put anything we placed back into the inventory, then close
            for (int s = 0; s < 2; s++) {
                if (!m.getSlot(s).getItem().isEmpty()) {
                    mc.gameMode.handleContainerInput(m.containerId, s, 0, ContainerInput.QUICK_MOVE, p);
                }
            }
            p.closeContainer();
        }
    }

    String failure() {
        return failure;
    }
}
