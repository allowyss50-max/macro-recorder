package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Never use a tool below Settings.minToolDurabilityPercent (default 10%). Public so other
 * modules (executor, inventory, combat) can ask before picking a tool.
 */
public final class ToolGuard {
    private ToolGuard() {}

    public static boolean isUsable(ItemStack s) {
        if (s == null || s.isEmpty()) return true;
        return !SafetyRules.toolTooWorn(s.isDamageableItem(), s.getDamageValue(), s.getMaxDamage(),
                Settings.minToolDurabilityPercent);
    }

    public static int percentLeft(ItemStack s) {
        return s.isDamageableItem() ? SafetyRules.durabilityPercentLeft(s.getDamageValue(), s.getMaxDamage()) : 100;
    }

    /**
     * While the player is mining or attacking with a worn tool: switch to an identical tool with
     * durability left, or return a stop reason. null = fine.
     */
    static String check(Minecraft mc) {
        LocalPlayer p = mc.player;
        boolean swinging = mc.options.keyAttack.isDown() || mc.gameMode.isDestroying();
        if (!swinging) return null;
        Inventory inv = p.getInventory();
        ItemStack held = inv.getItem(inv.getSelectedSlot());
        if (isUsable(held)) return null;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (i != inv.getSelectedSlot() && s.getItem() == held.getItem() && isUsable(s)) {
                inv.setSelectedSlot(i);
                return null;
            }
        }
        mc.options.keyAttack.setDown(false);
        if (mc.gameMode.isDestroying()) mc.gameMode.stopDestroyBlock();
        return "Stopped: " + held.getHoverName().getString() + " is almost broken (" + percentLeft(held)
                + "% left, minimum " + Settings.minToolDurabilityPercent + "%)";
    }
}
