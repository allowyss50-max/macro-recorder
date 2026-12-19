package dev.buildingmod.macro.inventory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Creative mode: any block or item comes straight from the creative inventory, like picking it from a
 * creative tab. No chest, no /shop, no crafting, no screen: the stack is put in a slot on the client and the
 * same "set creative slot" packet the creative inventory screen sends tells the server, all in one tick.
 *
 * Slot numbers: Inventory indexing (0-8 hotbar, 9-35 main). The packet uses the player's InventoryMenu
 * numbering, where hotbar slot i is 36 + i and main slot i (9..35) keeps its number.
 */
public final class CreativeSupply {
    private CreativeSupply() {}

    /** True when the player is in creative mode (items are free and the server accepts creative slots). */
    public static boolean active(Minecraft mc) {
        LocalPlayer p = mc.player;
        return p != null && mc.gameMode != null && mc.level != null && p.isCreative();
    }

    /** The item for an item id, or null when it does not exist / is not usable in this world. */
    static Item item(Minecraft mc, String itemId) {
        Identifier key = Identifier.tryParse(itemId == null ? "" : itemId);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return null;
        Item item = BuiltInRegistries.ITEM.getValue(key);
        if (item == null || item == Items.AIR) return null;
        if (mc.level != null && !item.isEnabled(mc.level.enabledFeatures())) return null;
        return item;
    }

    /**
     * Puts a full stack of itemId into a hotbar slot and selects it. The slot is chosen like a normal refill
     * ({@link HotbarPlanner#targetHotbarSlot}); what was there is first moved to a free inventory slot, so the
     * player's own items are never lost. Returns false (nothing changed) when it can't: not creative, unknown
     * item, or every slot is taken by items that can't be recreated (tools with damage, named items...).
     */
    static boolean giveToHotbar(Minecraft mc, String itemId) {
        if (!active(mc)) return false;
        Item item = item(mc, itemId);
        if (item == null) return false;
        Inventory inv = mc.player.getInventory();
        int slot = HotbarPlanner.targetHotbarSlot(InvUtil.ids(inv), inv.getSelectedSlot(),
                i -> InvUtil.isProtected(inv.getItem(i)));
        slot = makeRoom(mc, inv, slot);
        if (slot < 0) return false;
        set(mc, slot, new ItemStack(item, item.getDefaultMaxStackSize()));
        InvUtil.select(mc, slot);
        return true;
    }

    /**
     * Timeline replay: makes hotbar slot `slot` hold itemId (a full stack), keeping what was there in a free
     * inventory slot. Does nothing when the slot already holds it. Returns true when the slot holds it after.
     */
    static boolean giveToSlot(Minecraft mc, int slot, String itemId) {
        if (!active(mc) || slot < 0 || slot > 8) return false;
        Item item = item(mc, itemId);
        if (item == null) return false;
        Inventory inv = mc.player.getInventory();
        ItemStack there = inv.getItem(slot);
        if (!there.isEmpty() && there.getItem() == item) return true;
        if (!there.isEmpty()) {
            int free = freeMainSlot(inv);
            if (free >= 0) set(mc, free, there.copy());
            else if (!replaceable(there)) return false; // never destroy a tool or a named item
        }
        set(mc, slot, new ItemStack(item, item.getDefaultMaxStackSize()));
        return true;
    }

    private static int freeMainSlot(Inventory inv) {
        for (int i = 9; i < 36; i++) if (inv.getItem(i).isEmpty()) return i;
        return -1;
    }

    /** fetchMore in creative: `count` more of itemId (whole stacks, at most 9) into free slots. */
    static boolean giveMore(Minecraft mc, String itemId, int count) {
        if (!active(mc)) return false;
        Item item = item(mc, itemId);
        if (item == null) return false;
        Inventory inv = mc.player.getInventory();
        int max = Math.max(1, item.getDefaultMaxStackSize());
        int stacks = Math.max(1, Math.min(9, (count + max - 1) / max));
        int given = 0;
        for (int i = 9; i < 36 + 9 && given < stacks; i++) {
            int s = i % 36; // main inventory first, then the hotbar
            if (!inv.getItem(s).isEmpty()) continue;
            set(mc, s, new ItemStack(item, Math.min(max, count - given * max)));
            given++;
        }
        return given > 0;
    }

    /**
     * Frees hotbar slot `slot` for a new stack: empty already, or its stack moves to an empty main slot, or its
     * stack is a plain item the creative inventory gives again for free. Otherwise tries the other hotbar slots.
     * Returns the slot to use, or -1.
     */
    private static int makeRoom(Minecraft mc, Inventory inv, int slot) {
        if (slot >= 0 && slot < 9 && inv.getItem(slot).isEmpty()) return slot;
        int free = freeMainSlot(inv);
        if (free >= 0 && slot >= 0 && slot < 9) {
            set(mc, free, inv.getItem(slot).copy());
            set(mc, slot, ItemStack.EMPTY);
            return slot;
        }
        // Inventory full: only overwrite a stack that is plain (no damage, name, enchantments...) and not a tool.
        if (slot >= 0 && slot < 9 && replaceable(inv.getItem(slot))) return slot;
        for (int i = 0; i < 9; i++) if (replaceable(inv.getItem(i))) return i;
        return -1;
    }

    private static boolean replaceable(ItemStack s) {
        return s.isEmpty() || (!InvUtil.isProtected(s) && s.getComponentsPatch().isEmpty());
    }

    /** Sets Inventory slot `slot` here and on the server (creative slot packet). */
    private static void set(Minecraft mc, int slot, ItemStack stack) {
        LocalPlayer p = mc.player;
        p.getInventory().setItem(slot, stack);
        int menuSlot = slot < 9 ? 36 + slot : slot;
        mc.gameMode.handleCreativeModeItemAdd(stack, menuSlot);
        p.inventoryMenu.broadcastChanges();
    }
}
