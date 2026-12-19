package dev.buildingmod.macro.craft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.display.*;

import java.util.*;

/**
 * Crafting recipes the client knows: the player's recipe book (the server sends every unlocked recipe
 * with its ingredients). Locked recipes are unknown to the client, so they can't be crafted here.
 */
final class Recipes {
    private Recipes() {}

    static List<CraftPlanner.Recipe> known(Minecraft mc) {
        List<CraftPlanner.Recipe> out = new ArrayList<>();
        if (mc.player == null || mc.level == null) return out;
        ContextMap ctx = SlotDisplayContext.fromLevel(mc.level);
        for (RecipeCollection col : mc.player.getRecipeBook().getCollections()) {
            for (RecipeDisplayEntry e : col.getRecipes()) {
                RecipeDisplay d = e.display();
                boolean table;
                if (d instanceof ShapedCraftingRecipeDisplay s) table = s.width() > 2 || s.height() > 2;
                else if (d instanceof ShapelessCraftingRecipeDisplay s) table = s.ingredients().size() > 4;
                else continue; // furnace, smithing, stonecutter… are not crafting
                Optional<List<Ingredient>> req = e.craftingRequirements();
                if (req.isEmpty()) continue;
                List<ItemStack> results = e.resultItems(ctx);
                if (results.isEmpty() || results.get(0).isEmpty()) continue;
                ItemStack res = results.get(0);
                List<List<String>> slots = new ArrayList<>();
                for (Ingredient ing : req.get()) {
                    List<String> alts = new ArrayList<>();
                    ing.items().forEach((Holder<Item> h) -> alts.add(h.getRegisteredName()));
                    if (!alts.isEmpty()) slots.add(alts);
                }
                if (slots.isEmpty()) continue;
                out.add(new CraftPlanner.Recipe(e.id(), id(res), res.getCount(), slots, table));
            }
        }
        return out;
    }

    static String id(ItemStack s) {
        return s == null || s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    /** Item counts in the 36 main slots. */
    static Map<String, Integer> inventory(Minecraft mc) {
        Map<String, Integer> m = new HashMap<>();
        if (mc.player == null) return m;
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) m.merge(id(s), s.getCount(), Integer::sum);
        }
        return m;
    }
}
