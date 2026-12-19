package dev.buildingmod.macro.materials;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.MaterialPlanner;
import dev.buildingmod.macro.config.ItemSources;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** V2 MaterialPlanner: world checks + inventory + last-seen source chests around {@link MaterialMath}. */
public final class MaterialPlannerImpl implements MaterialPlanner {
    private final ChestContents chests;

    public MaterialPlannerImpl(ChestContents chests) {
        this.chests = chests;
    }

    @Override
    public Map<String, Integer> required(Minecraft mc, MacroProgram program) {
        return MaterialMath.required(program, (dim, pos, blockId) -> isPlaced(mc, dim, pos, blockId),
                MaterialPlannerImpl::itemForBlock);
    }

    @Override
    public Map<String, Integer> available(Minecraft mc) {
        Map<String, Integer> out = new TreeMap<>(inventory(mc));
        inChests().forEach((k, v) -> out.merge(k, v, Integer::sum));
        return out;
    }

    /** Items carried by the player (main inventory + hotbar). */
    public Map<String, Integer> inventory(Minecraft mc) {
        Map<String, Integer> out = new HashMap<>();
        if (mc.player == null) return out;
        for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
            if (!s.isEmpty()) out.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
        }
        return out;
    }

    /** Sum of the last-seen contents of every configured source chest. */
    public Map<String, Integer> inChests() {
        Map<String, Integer> out = new HashMap<>();
        for (ItemSources.ChestSource c : ItemSources.allChests()) {
            ChestContents.Snapshot s = chests.get(ChestContents.key(c.dimension(), c.x(), c.y(), c.z()));
            if (s != null) s.items().forEach((k, v) -> out.merge(k, v, Integer::sum));
        }
        return out;
    }

    /** Last-seen contents of one chest, or null if never opened. */
    public ChestContents.Snapshot seen(ItemSources.ChestSource c) {
        return chests.get(ChestContents.key(c.dimension(), c.x(), c.y(), c.z()));
    }

    private static boolean isPlaced(Minecraft mc, String dim, BlockPos pos, String blockId) {
        if (mc.level == null || !mc.level.dimension().identifier().toString().equals(dim)) return false;
        if (!mc.level.isLoaded(pos)) return false;
        return BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock()).toString().equals(blockId);
    }

    /** Block id -> the item that places it (redstone_wire -> redstone); "" when there is none. */
    static String itemForBlock(String blockId) {
        Identifier id = Identifier.tryParse(blockId);
        if (id == null) return blockId;
        Block b = BuiltInRegistries.BLOCK.getValue(id);
        Item item = b.asItem();
        if (item == Items.AIR) return "";
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}
