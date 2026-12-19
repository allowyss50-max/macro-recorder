package dev.buildingmod.macro.drill;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.config.ConfigPaths;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The player's special tools (config/macrorecorder/special_tools.json) and how to find them in the
 * inventory. Area tools are never picked by the normal "best tool" logic (tool upkeep, inventory,
 * Baritone): only the BreakToolPicker (drill package) uses them, when the whole cube is safe to break.
 */
public final class SpecialTools {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<SpecialTool> TOOLS = new CopyOnWriteArrayList<>();

    private SpecialTools() {}

    public static Path file() {
        return ConfigPaths.root().resolve("special_tools.json");
    }

    public static List<SpecialTool> all() {
        return List.copyOf(TOOLS);
    }

    public static void add(SpecialTool t) {
        TOOLS.add(t);
        save();
    }

    public static void set(int i, SpecialTool t) {
        if (i >= 0 && i < TOOLS.size()) {
            TOOLS.set(i, t);
            save();
        }
    }

    public static void remove(int i) {
        if (i >= 0 && i < TOOLS.size()) {
            TOOLS.remove(i);
            save();
        }
    }

    public static void load() {
        TOOLS.clear();
        Path f = file();
        if (!Files.exists(f)) return;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(f));
            JsonArray arr = root.isJsonObject() ? root.getAsJsonObject().getAsJsonArray("tools") : root.getAsJsonArray();
            if (arr == null) return;
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                TOOLS.add(new SpecialTool(str(o, "itemId"), str(o, "match"),
                        o.has("size") ? o.get("size").getAsInt() : 1,
                        o.has("instamine") && o.get("instamine").getAsBoolean()));
            }
        } catch (Exception e) {
            LOG.warn("Could not read {}; no special tools loaded", f, e);
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    public static void save() {
        JsonArray arr = new JsonArray();
        for (SpecialTool t : TOOLS) {
            JsonObject o = new JsonObject();
            o.addProperty("itemId", t.itemId());
            o.addProperty("match", t.match());
            o.addProperty("size", t.size());
            o.addProperty("instamine", t.instamine());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("tools", arr);
        try {
            Files.createDirectories(file().getParent());
            Path tmp = file().resolveSibling(file().getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root));
            try {
                Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOG.warn("Could not save {}", file(), e);
        }
    }

    // ------------------------------------------------------------------ matching

    public static String itemId(ItemStack s) {
        return s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    /** The texts a rule's "match" is looked for in: name, lore lines, custom item data. */
    public static List<String> texts(ItemStack s) {
        List<String> out = new ArrayList<>();
        try {
            out.add(s.getHoverName().getString());
            ItemLore lore = s.get(DataComponents.LORE);
            if (lore != null) for (Component c : lore.lines()) out.add(c.getString());
            Object data = s.get(DataComponents.CUSTOM_DATA);
            if (data != null) out.add(String.valueOf(data));
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("Could not read item texts", e);
        }
        return out;
    }

    /**
     * The first rule this item matches, or null (normal item). Does NOT look at Settings.useSpecialTools:
     * a drill stays a drill when special tools are off, so the normal tool logic still never picks it.
     */
    public static SpecialTool of(ItemStack s) {
        if (s == null || s.isEmpty() || TOOLS.isEmpty()) return null;
        String id = itemId(s);
        List<String> texts = null;
        for (SpecialTool t : TOOLS) {
            if (!t.itemId().isEmpty() && !t.itemId().equals(id)) continue;
            if (texts == null) texts = texts(s);
            if (t.matches(id, texts)) return t;
        }
        return null;
    }

    /** True for a drill that breaks more than one block: never hold it unless DrillPicker found its whole cube safe. */
    public static boolean isArea(ItemStack s) {
        SpecialTool t = of(s);
        return t != null && t.isArea();
    }

    /** A special tool found in the inventory. slot = Inventory slot 0..35 (0..8 = hotbar). */
    public record Found(int slot, SpecialTool tool, ItemStack stack) {}

    /** Special tools the mod may USE now (empty when Settings.useSpecialTools is off). */
    public static List<Found> inInventory(Inventory inv) {
        List<Found> out = new ArrayList<>();
        if (TOOLS.isEmpty() || !Settings.useSpecialTools) return out;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            SpecialTool t = of(s);
            if (t != null) out.add(new Found(i, t, s));
        }
        return out;
    }

    /** True if any area tool is in the 36 inventory slots (whether special tools are on or off). */
    public static boolean hasAreaTool(Inventory inv) {
        if (TOOLS.isEmpty()) return false;
        for (int i = 0; i < 36; i++) if (isArea(inv.getItem(i))) return true;
        return false;
    }

    /** Biggest area size among the tools in the inventory (1 if none). */
    public static int biggestArea(Inventory inv) {
        int best = 1;
        for (Found f : inInventory(inv)) best = Math.max(best, f.tool().size());
        return best;
    }

    /**
     * Puts the item of inventory slot into the hand: selects it if it is in the hotbar, else swaps it into
     * a free (or the current) hotbar slot like pressing a number key over it.
     */
    public static void hold(Minecraft mc, int slot) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || slot < 0 || slot > 35) return;
        Inventory inv = p.getInventory();
        if (slot < 9) {
            if (inv.getSelectedSlot() != slot) inv.setSelectedSlot(slot);
            return;
        }
        int target = inv.getSelectedSlot();
        for (int h = 0; h < 9; h++) {
            if (inv.getItem(h).isEmpty()) {
                target = h;
                break;
            }
        }
        if (isArea(inv.getItem(target))) {
            // never push a drill out by accident into a slot we then select for normal work: any other slot
            for (int h = 0; h < 9; h++) if (!isArea(inv.getItem(h))) { target = h; break; }
        }
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, slot, target, ContainerInput.SWAP, p);
        inv.setSelectedSlot(target);
    }

    /**
     * If the hand holds an area tool, switch to a hotbar slot without one (prefer an instamine tool, then
     * an empty slot, then anything else). Used before normal mining and while Baritone walks and digs.
     * Returns false if every hotbar slot has an area tool.
     */
    public static boolean putAwayAreaTool(Inventory inv) {
        if (!isArea(inv.getItem(inv.getSelectedSlot()))) return true;
        int empty = -1, other = -1;
        for (int h = 0; h < 9; h++) {
            ItemStack s = inv.getItem(h);
            SpecialTool t = of(s);
            if (t != null && !t.isArea() && t.instamine()) {
                inv.setSelectedSlot(h);
                return true;
            }
            if (s.isEmpty() && empty < 0) empty = h;
            else if (t == null && other < 0) other = h;
        }
        int pick = empty >= 0 ? empty : other;
        if (pick < 0) return false;
        inv.setSelectedSlot(pick);
        return true;
    }
}
