package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Eats when food <= Settings.autoEatAtFood (default 12) and keeps eating until the bar is full.
 * Looks straight up while eating so the use key never opens a chest or door at the crosshair,
 * then restores the slot and the view.
 */
final class AutoEat {
    private boolean active;
    private int prevSlot;
    private float prevYaw, prevPitch;
    private boolean warnedNoFood;

    boolean isActive() { return active; }

    /** @return true while eating (the executor must wait). */
    boolean tick(Minecraft mc, boolean allowStart) {
        LocalPlayer p = mc.player;
        int food = p.getFoodData().getFoodLevel();
        if (!active) {
            if (!allowStart || !SafetyRules.shouldStartEating(Settings.autoEat, food, Settings.autoEatAtFood)) {
                if (food > Settings.autoEatAtFood) warnedNoFood = false;
                return false;
            }
            if (bestFoodSlot(mc) < 0) {
                if (!warnedNoFood) SafetyMonitorImpl.LOG.info("Auto-eat: hungry but no safe food in the inventory");
                warnedNoFood = true;
                return false;
            }
            active = true;
            prevSlot = p.getInventory().getSelectedSlot();
            prevYaw = p.getYRot();
            prevPitch = p.getXRot();
        }
        if (!SafetyRules.keepEating(food) || !Settings.autoEat) { finish(mc); return false; }
        ItemStack held = p.getMainHandItem();
        if (!isGoodFood(held)) {
            if (p.isUsingItem()) p.releaseUsingItem();
            int slot = bestFoodSlot(mc);
            if (slot < 0) { finish(mc); return false; }
            Hands.select(p, slot);
            return true;
        }
        p.setXRot(-90f);
        mc.options.keyUse.setDown(true); // keeps the bite going; vanilla releases it otherwise
        if (!p.isUsingItem()) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        return true;
    }

    void finish(Minecraft mc) {
        if (!active) return;
        active = false;
        mc.options.keyUse.setDown(false);
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (p.isUsingItem()) p.releaseUsingItem();
        Hands.select(p, prevSlot);
        p.setYRot(prevYaw);
        p.setXRot(prevPitch);
    }

    /** Hotbar slot of the best safe food (moving one in from the inventory if needed), or -1. */
    private static int bestFoodSlot(Minecraft mc) {
        LocalPlayer p = mc.player;
        int best = -1;
        float bestScore = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!isGoodFood(s)) continue;
            FoodProperties f = s.get(DataComponents.FOOD);
            float score = SafetyRules.foodScore(f.nutrition(), f.saturation());
            if (i < 9) score += 0.01f; // prefer what is already in the hotbar
            if (score > bestScore) { bestScore = score; best = i; }
        }
        if (best < 0 || best < 9) return best;
        final ItemStack wanted = p.getInventory().getItem(best);
        return Hands.ensureInHotbar(mc, s -> ItemStack.isSameItemSameComponents(s, wanted));
    }

    /** Real food without bad effects, teleports, or that is too valuable to eat automatically. */
    static boolean isGoodFood(ItemStack s) {
        if (s.isEmpty()) return false;
        FoodProperties f = s.get(DataComponents.FOOD);
        if (f == null || f.nutrition() <= 0) return false;
        return !(s.is(Items.ROTTEN_FLESH) || s.is(Items.SPIDER_EYE) || s.is(Items.POISONOUS_POTATO)
                || s.is(Items.PUFFERFISH) || s.is(Items.CHORUS_FRUIT) || s.is(Items.SUSPICIOUS_STEW)
                || s.is(Items.CHICKEN) || s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE));
    }
}
