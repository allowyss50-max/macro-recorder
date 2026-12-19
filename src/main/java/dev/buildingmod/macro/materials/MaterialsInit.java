package dev.buildingmod.macro.materials;

import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ItemSources;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * V2: sets V3Services.materials, and remembers what is inside every container the player (or the
 * mod) opens, so the dry run can count items in manually prepared chests.
 */
public final class MaterialsInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final ChestContents CONTENTS = new ChestContents();
    private static MaterialPlannerImpl planner;

    private MaterialsInit() {}

    public static void init() {
        try {
            CONTENTS.load(ConfigPaths.chestContents());
        } catch (Exception e) {
            LOG.warn("Could not read chest_contents.json", e);
        }
        planner = new MaterialPlannerImpl(CONTENTS);
        V3Services.materials = planner;

        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> cs) || screen instanceof InventoryScreen
                    || screen instanceof CreativeModeInventoryScreen) return;
            if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || mc.level == null) {
                return;
            }
            BlockPos p = hit.getBlockPos();
            String key = ChestContents.key(mc.level.dimension().identifier().toString(), p.getX(), p.getY(), p.getZ());
            // Contents arrive a tick after the screen opens: snapshot every tick and once more on close.
            ScreenEvents.afterTick(screen).register(s -> snapshot(mc, cs, key));
            ScreenEvents.remove(screen).register(s -> {
                snapshot(mc, cs, key);
                save();
            });
        });
    }

    /** The planner with the extra inventory/chest breakdown the dry-run screen shows; null before init. */
    public static MaterialPlannerImpl planner() {
        return planner;
    }

    private static void snapshot(Minecraft mc, AbstractContainerScreen<?> screen, String key) {
        if (mc.player == null) return;
        AbstractContainerMenu menu = screen.getMenu();
        Map<String, Integer> items = new HashMap<>();
        boolean any = false;
        for (Slot s : menu.slots) {
            if (s.container == mc.player.getInventory()) continue;
            any = true;
            ItemStack st = s.getItem();
            if (!st.isEmpty()) items.merge(BuiltInRegistries.ITEM.getKey(st.getItem()).toString(), st.getCount(), Integer::sum);
        }
        if (any) CONTENTS.put(key, items, System.currentTimeMillis());
    }

    /** Writes chest_contents.json (source chests only). */
    public static void save() {
        Set<String> keep = new HashSet<>();
        for (ItemSources.ChestSource c : ItemSources.allChests()) {
            keep.add(ChestContents.key(c.dimension(), c.x(), c.y(), c.z()));
        }
        try {
            CONTENTS.save(ConfigPaths.chestContents(), keep::contains);
        } catch (Exception e) {
            LOG.warn("Could not save chest_contents.json", e);
        }
    }
}
