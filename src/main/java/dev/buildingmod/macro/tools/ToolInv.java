package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.v4.BreakToolPicker;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.safety.ToolGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Minecraft-side helpers for looking at the player's tools. Slots are Inventory slots 0..35. */
final class ToolInv {
    private ToolInv() {}

    static final String XP_BOTTLE = "minecraft:experience_bottle";

    static String id(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    static BlockState state(String blockId) {
        if (blockId == null || blockId.isEmpty() || blockId.equals("*")) return null;
        Identifier id = Identifier.tryParse(blockId);
        if (id == null) return null;
        Block b = BuiltInRegistries.BLOCK.getValue(id);
        return b.defaultBlockState();
    }

    static ItemStack stackOf(String itemId) {
        Identifier id = Identifier.tryParse(itemId);
        if (id == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.getValue(id);
        return item.getDefaultInstance();
    }

    static ToolKind kindFor(BlockState s) {
        if (s.is(BlockTags.MINEABLE_WITH_PICKAXE)) return ToolKind.PICKAXE;
        if (s.is(BlockTags.MINEABLE_WITH_AXE)) return ToolKind.AXE;
        if (s.is(BlockTags.MINEABLE_WITH_SHOVEL)) return ToolKind.SHOVEL;
        if (s.is(BlockTags.MINEABLE_WITH_HOE)) return ToolKind.HOE;
        return null;
    }

    /** Not too worn: passes safety's ToolGuard and keeps our small margin above it. */
    static boolean usable(ItemStack s) {
        if (s.isEmpty()) return false;
        if (isAreaTool(s)) return false; // v4: a drill breaks a whole cube; only the drill picker may hold it
        if (!ToolGuard.isUsable(s)) return false;
        return !s.isDamageableItem()
                || !Wear.nearlyWorn(s.getDamageValue(), s.getMaxDamage(), Settings.minToolDurabilityPercent);
    }

    /** v4: a server drill (breaks 3x3x3 / 5x5x5). Normal tool logic never picks one. */
    static boolean isAreaTool(ItemStack s) {
        BreakToolPicker p = V4Services.breakTools;
        try {
            return p != null && p.isAreaTool(s);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** The item helps with this block: correct for drops when that matters, else simply faster than a hand. */
    static boolean helps(ItemStack s, BlockState state) {
        if (s.isEmpty()) return false;
        if (state.requiresCorrectToolForDrops()) return s.isCorrectToolForDrops(state);
        return s.getDestroySpeed(state) > 1f;
    }

    /** Best usable tool slot (0..35) for the block, or -1. Fastest first, then more durability, then hotbar. */
    static int bestSlot(Inventory inv, BlockState state) {
        int best = -1;
        float bestSpeed = 0;
        int bestLeft = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!helps(s, state) || !usable(s)) continue;
            float speed = s.getDestroySpeed(state);
            int left = s.isDamageableItem() ? s.getMaxDamage() - s.getDamageValue() : Integer.MAX_VALUE;
            boolean better = speed > bestSpeed
                    || (speed == bestSpeed && left > bestLeft)
                    || (speed == bestSpeed && left == bestLeft && i < 9 && best >= 9);
            if (better) {
                best = i;
                bestSpeed = speed;
                bestLeft = left;
            }
        }
        return best;
    }

    static int countUsable(Inventory inv, BlockState state) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (helps(s, state) && usable(s)) n++;
        }
        return n;
    }

    static int count(Inventory inv, String itemId) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && id(s).equals(itemId)) n += s.getCount();
        }
        return n;
    }

    static int find(Inventory inv, String itemId) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && id(s).equals(itemId)) return i;
        }
        return -1;
    }

    static boolean hasMending(ItemStack s) {
        for (Holder<Enchantment> e : s.getEnchantments().keySet()) {
            if (e.is(Enchantments.MENDING)) return true;
        }
        return false;
    }

    /** A worn (not usable) tool that would help with the block and has Mending, or -1. */
    static int wornMendingSlot(Inventory inv, BlockState state) {
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (helps(s, state) && s.isDamageableItem() && !usable(s) && hasMending(s)) return i;
        }
        return -1;
    }

    /** Hotbar slot to receive an item from the main inventory: empty first, then a worn tool, then the selected one. */
    static int freeHotbarSlot(Inventory inv) {
        for (int h = 0; h < 9; h++) if (inv.getItem(h).isEmpty()) return h;
        for (int h = 0; h < 9; h++) {
            ItemStack s = inv.getItem(h);
            if (s.isDamageableItem() && !usable(s)) return h;
        }
        return inv.getSelectedSlot();
    }

    /** Swap a main inventory slot (9..35) with a hotbar slot, like pressing a number key over it. */
    static void swapIntoHotbar(Minecraft mc, int invSlot, int hotbar) {
        LocalPlayer p = mc.player;
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, invSlot, hotbar, ContainerInput.SWAP, p);
    }

    /** Swap an inventory slot with the offhand (the F key in the inventory screen). Calling it twice undoes it. */
    static void swapWithOffhand(Minecraft mc, int invSlot) {
        LocalPlayer p = mc.player;
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, Wear.inventoryMenuSlot(invSlot), 40,
                ContainerInput.SWAP, p);
    }

    static void select(LocalPlayer p, int hotbar) {
        if (hotbar >= 0 && hotbar <= 8 && p.getInventory().getSelectedSlot() != hotbar) {
            p.getInventory().setSelectedSlot(hotbar);
        }
    }

    static void say(Minecraft mc, String msg) {
        if (mc.player != null) {
            dev.buildingmod.macro.ui.Notice.remember(msg);
            mc.player.sendSystemMessage(Component.literal("§7[Macro] §f" + msg));
        }
    }
}
