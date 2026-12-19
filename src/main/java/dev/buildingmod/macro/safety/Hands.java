package dev.buildingmod.macro.safety;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/** Small client-side helpers: hotbar selection, looking at a block, placing and breaking. */
final class Hands {
    private Hands() {}

    static final double REACH = 4.5;

    /** Hotbar slot (0..8) of the best stack matching the filter, or -1. */
    static int findHotbar(LocalPlayer p, Predicate<ItemStack> filter) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 9; i++) if (filter.test(inv.getItem(i))) return i;
        return -1;
    }

    /**
     * Makes a matching stack available in the hotbar and returns its slot, or -1 if there is none.
     * Main-inventory stacks are swapped into an empty hotbar slot (or the selected one).
     */
    static int ensureInHotbar(Minecraft mc, Predicate<ItemStack> filter) {
        LocalPlayer p = mc.player;
        int slot = findHotbar(p, filter);
        if (slot >= 0) return slot;
        Inventory inv = p.getInventory();
        for (int i = 9; i < 36; i++) {
            if (!filter.test(inv.getItem(i))) continue;
            int target = p.getInventory().getSelectedSlot();
            for (int h = 0; h < 9; h++) if (inv.getItem(h).isEmpty()) { target = h; break; }
            swapIntoHotbar(mc, i, target);
            return filter.test(inv.getItem(target)) ? target : -1;
        }
        return -1;
    }

    /** Swaps main-inventory slot invSlot (9..35) with hotbar slot (0..8), like pressing a number key in the inventory. */
    static void swapIntoHotbar(Minecraft mc, int invSlot, int hotbar) {
        LocalPlayer p = mc.player;
        // InventoryMenu slot ids 9..35 are the main inventory, same numbers as Inventory.
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, invSlot, hotbar, ContainerInput.SWAP, p);
    }

    static void select(LocalPlayer p, int slot) {
        if (slot >= 0 && slot <= 8 && p.getInventory().getSelectedSlot() != slot) p.getInventory().setSelectedSlot(slot);
    }

    static void lookAt(LocalPlayer p, Vec3 target) {
        Vec3 eye = p.getEyePosition();
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        p.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, h)));
    }

    static boolean inReach(LocalPlayer p, BlockPos pos) {
        return p.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= REACH;
    }

    /** A block we can click against without opening or toggling it. */
    static boolean isPlaceAgainst(Minecraft mc, BlockPos pos) {
        BlockState s = mc.level.getBlockState(pos);
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (s.getCollisionShape(mc.level, pos).isEmpty()) return false;
        if (s.hasBlockEntity()) return false; // chests, furnaces, signs...
        return !(s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS) || s.is(BlockTags.BUTTONS)
                || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.BEDS) || s.is(BlockTags.SHULKER_BOXES));
    }

    /** Places the held block into target by clicking a solid neighbour. @return false if no neighbour works. */
    static boolean placeInto(Minecraft mc, BlockPos target) {
        LocalPlayer p = mc.player;
        for (Direction d : Direction.values()) {
            BlockPos against = target.relative(d);
            if (!isPlaceAgainst(mc, against)) continue;
            Direction face = d.getOpposite();
            Vec3 hit = Vec3.atCenterOf(target).add(d.getStepX() * 0.5, d.getStepY() * 0.5, d.getStepZ() * 0.5);
            lookAt(p, hit);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, against, false));
            return true;
        }
        return false;
    }

    /** One tick of mining the block at pos. */
    static void mine(Minecraft mc, BlockPos pos, Direction face) {
        LocalPlayer p = mc.player;
        lookAt(p, Vec3.atCenterOf(pos));
        mc.gameMode.continueDestroyBlock(pos, face);
    }

    /** Hotbar slot with the fastest usable (not too worn) tool for the block, or the current slot. */
    static int bestToolSlot(LocalPlayer p, BlockState state) {
        Inventory inv = p.getInventory();
        int best = inv.getSelectedSlot();
        float bestSpeed = ToolGuard.isUsable(inv.getItem(best)) && !isAreaTool(inv.getItem(best))
                ? inv.getItem(best).getDestroySpeed(state) : 0f;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (!ToolGuard.isUsable(s) || isAreaTool(s)) continue;
            float speed = s.getDestroySpeed(state);
            if (speed > bestSpeed) { bestSpeed = speed; best = i; }
        }
        if (bestSpeed <= 1f) {
            // Nothing helps: use an empty hand / non-tool rather than wearing down a worn tool.
            for (int i = 0; i < 9; i++) if (!inv.getItem(i).isDamageableItem() && !isAreaTool(inv.getItem(i))) return i;
        }
        if (isAreaTool(inv.getItem(best))) {
            for (int i = 0; i < 9; i++) if (!isAreaTool(inv.getItem(i))) return i;
        }
        return best;
    }

    /** v4: a server drill (breaks 3x3x3 / 5x5x5): digging out never uses one (it could hit the build). */
    static boolean isAreaTool(ItemStack s) {
        var p = dev.buildingmod.macro.api.v4.V4Services.breakTools;
        try {
            return p != null && p.isAreaTool(s);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
