package dev.buildingmod.macro.inventory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/** Small helpers around the player inventory (Inventory indexing: 0-8 hotbar, 9-35 main). */
final class InvUtil {
    private InvUtil() {}

    static String id(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Ids of slots 0..35. */
    static String[] ids(Inventory inv) {
        String[] a = new String[36];
        for (int i = 0; i < 36; i++) a[i] = id(inv.getItem(i));
        return a;
    }

    /** Count of itemId in the 36 main slots plus the offhand. */
    static int count(Inventory inv, String itemId) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (itemId.equals(id(s))) n += s.getCount();
        }
        // offhand is slot 40 in Inventory indexing
        if (inv.getContainerSize() > 40) {
            ItemStack off = inv.getItem(40);
            if (itemId.equals(id(off))) n += off.getCount();
        }
        return n;
    }

    static int freeSlots(Inventory inv) {
        int n = 0;
        for (int i = 0; i < 36; i++) if (inv.getItem(i).isEmpty()) n++;
        return n;
    }

    /** Tools, weapons and food stay in the hotbar when we need room. */
    static boolean isProtected(ItemStack s) {
        if (s.isEmpty()) return false;
        if (s.isDamageableItem()) return true;
        String id = id(s);
        return id.endsWith("_sword") || id.endsWith("_pickaxe") || id.endsWith("_axe") || id.endsWith("_shovel")
                || id.endsWith("_hoe") || id.contains("cooked_") || id.equals("minecraft:bread")
                || id.equals("minecraft:golden_carrot") || id.equals("minecraft:golden_apple")
                || id.equals("minecraft:enchanted_golden_apple") || id.equals("minecraft:baked_potato")
                || id.equals("minecraft:steak");
    }

    /** Swap Inventory slot `from` (9..35) with hotbar slot `hotbar` (0..8) through the player's own inventory menu. */
    static void swapIntoHotbar(Minecraft mc, int from, int hotbar) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        // InventoryMenu: main inventory 9..35 keeps the same index; SWAP with button = hotbar index.
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, from, hotbar, ContainerInput.SWAP, p);
    }

    /**
     * Swaps inventory slot `from` (9..35) into hotbar slot `hotbar` and selects it, in one tick.
     * True when the hand now holds `itemId` on the client (the swap click is applied locally right away),
     * so the caller can go on in the same tick instead of waiting for the server.
     */
    static boolean swapAndSelect(Minecraft mc, int from, int hotbar, String itemId) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || hotbar < 0 || hotbar > 8) return false;
        swapIntoHotbar(mc, from, hotbar);
        select(mc, hotbar);
        return itemId != null && itemId.equals(id(p.getInventory().getItem(hotbar)));
    }

    static void select(Minecraft mc, int hotbar) {
        if (mc.player != null && mc.player.getInventory().getSelectedSlot() != hotbar) {
            mc.player.getInventory().setSelectedSlot(hotbar);
        }
    }

    static void say(Minecraft mc, String msg) {
        if (mc.player != null) {
            dev.buildingmod.macro.ui.Notice.remember(msg);
            mc.player.sendSystemMessage(Component.literal("§7[Macro] §f" + msg));
        }
    }

    static void overlay(Minecraft mc, String msg) {
        if (mc.player != null) dev.buildingmod.macro.ui.Notice.show(msg, 60);
    }
}
