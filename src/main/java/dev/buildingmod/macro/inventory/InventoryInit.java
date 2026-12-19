package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Services;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * W7 entry: registers the inventory module in {@link Services#inventory}.
 * Item sources and the spend total are owned by config.ItemSources (W4), which also records them.
 */
public final class InventoryInit {
    private InventoryInit() {}

    private static InventoryModule module;
    // containers the player opens by hand are remembered too, so later resupplies know what's inside
    private static AbstractContainerMenu seenMenu;
    private static String seenKey;
    private static int seenTicks;
    private static BlockPos lookedAt;

    public static void init() {
        module = new InventoryModule();
        Services.inventory = module;
        // Timeline playback: the recorded hotbar slot holds the recorded item when a click is replayed.
        dev.buildingmod.macro.playback.TimelineHooks.register(new HotbarTimelineHook());
        dev.buildingmod.macro.SafeTick.end("inventory", InventoryInit::endTick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            module.cancel(mc);
            module.memory().clear();
        });
    }

    private static void endTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        // the executor stopped (F9, failure, finished) while we were fetching: stop too
        if (module.busy() && (Services.executor == null || !Services.executor.isRunning())) module.cancel(mc);
        rememberOpenContainer(mc);
    }

    private static void rememberOpenContainer(Minecraft mc) {
        AbstractContainerMenu menu = Containers.openMenu(mc);
        if (menu == null) {
            seenMenu = null;
            if (mc.hitResult instanceof BlockHitResult bh && mc.hitResult.getType() == HitResult.Type.BLOCK) {
                lookedAt = bh.getBlockPos().immutable();
            } else {
                lookedAt = null;
            }
            return;
        }
        if (menu != seenMenu) {
            seenMenu = menu;
            seenTicks = 0;
            seenKey = null;
            if (lookedAt != null) {
                BlockEntity be = mc.level.getBlockEntity(lookedAt);
                if (be != null && Containers.isContainer(be)) seenKey = Containers.key(mc, lookedAt);
            }
        }
        if (seenKey != null && ++seenTicks > 3) module.memory().put(seenKey, Containers.contents(mc, menu));
    }
}
