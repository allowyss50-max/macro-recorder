package dev.buildingmod.macro.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where each item comes from when it runs out (item_sources.json). Per item one or more chests
 * (manually prepared staging chests) and a /shop source can be saved, but only one kind is active.
 * W7 reads this through {@link #get}; {@code chest} is always the first entry of {@code chests}.
 * Also keeps the running total spent on /shop, checked against Settings.shopSpendLimit.
 */
public final class ItemSources {
    public enum Kind { CHEST, SHOP }

    /** Chest (or barrel, shulker…) the player opened during setup. Absolute position. */
    public record ChestSource(String dimension, int x, int y, int z, String containerTitle) {}

    /**
     * One step of buying: type COMMAND (text without "/") or CLICK (a click in a GUI with the given
     * title). itemId on a CLICK is the item in the clicked slot, to check the shop layout did not change.
     */
    public record ShopStep(String type, String command, String title, int slot, int button, String clickType,
                           String itemId) {
        public static ShopStep command(String command) {
            return new ShopStep("COMMAND", command, "", -1, 0, "", "");
        }

        public static ShopStep click(String title, int slot, int button, String clickType, String itemId) {
            return new ShopStep("CLICK", "", title, slot, button, clickType, itemId);
        }
    }

    /** steps replay one purchase; quantity = how many items that purchase gave (inventory delta). */
    public record ShopSource(List<ShopStep> steps, int quantity) {}

    public static final class Entry {
        public String itemId;
        public Kind active;
        /** Primary chest = chests.get(0) (kept for v2 readers), or null. */
        public ChestSource chest;
        /** All chests for this item, in the order they were added. Never null after load. */
        public List<ChestSource> chests = new ArrayList<>();
        public ShopSource shop;

        public Entry(String itemId) {
            this.itemId = itemId;
        }

        /** Repairs files from v2 (single chest) and Gson-created entries (chests == null). */
        void normalize() {
            if (chests == null) chests = new ArrayList<>();
            else chests = new ArrayList<>(chests);
            chests.removeIf(java.util.Objects::isNull);
            if (chest != null && chests.stream().noneMatch(c -> samePlace(c, chest))) chests.add(0, chest);
            chest = chests.isEmpty() ? null : chests.get(0);
        }

        /** The active source kind, or null when none is set up. Falls back to whichever exists. */
        public Kind activeKind() {
            if (active == Kind.CHEST && chest != null) return Kind.CHEST;
            if (active == Kind.SHOP && shop != null) return Kind.SHOP;
            if (chest != null) return Kind.CHEST;
            if (shop != null) return Kind.SHOP;
            return null;
        }
    }

    private static final class Data {
        double spent = 0;
        List<Entry> items = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static double spent;
    private static Path file;

    private ItemSources() {}

    public static synchronized Entry get(String itemId) {
        return ENTRIES.get(itemId);
    }

    public static synchronized Entry getOrCreate(String itemId) {
        return ENTRIES.computeIfAbsent(itemId, Entry::new);
    }

    static boolean samePlace(ChestSource a, ChestSource b) {
        return a.x() == b.x() && a.y() == b.y() && a.z() == b.z()
                && java.util.Objects.equals(a.dimension(), b.dimension());
    }

    /** Every chest configured for any item, without duplicates. */
    public static synchronized List<ChestSource> allChests() {
        List<ChestSource> out = new ArrayList<>();
        for (Entry e : ENTRIES.values()) {
            e.normalize();
            for (ChestSource c : e.chests) if (out.stream().noneMatch(o -> samePlace(o, c))) out.add(c);
        }
        return out;
    }

    public static synchronized List<Entry> all() {
        return new ArrayList<>(ENTRIES.values());
    }

    public static synchronized void remove(String itemId) {
        ENTRIES.remove(itemId);
    }

    /** Makes chest the primary chest of the item (moved to the front if already listed). */
    public static synchronized void setChest(String itemId, ChestSource chest) {
        Entry e = getOrCreate(itemId);
        e.normalize();
        e.chests.removeIf(c -> samePlace(c, chest));
        e.chests.add(0, chest);
        e.chest = chest;
        e.active = Kind.CHEST;
    }

    /** Adds another chest for the item (ignored if that block is already listed). */
    public static synchronized void addChest(String itemId, ChestSource chest) {
        Entry e = getOrCreate(itemId);
        e.normalize();
        if (e.chests.stream().noneMatch(c -> samePlace(c, chest))) e.chests.add(chest);
        e.chest = e.chests.get(0);
        e.active = Kind.CHEST;
    }

    public static synchronized void removeChest(String itemId, int index) {
        Entry e = get(itemId);
        if (e == null) return;
        e.normalize();
        if (index >= 0 && index < e.chests.size()) e.chests.remove(index);
        e.chest = e.chests.isEmpty() ? null : e.chests.get(0);
    }

    /** Moves a chest to another position in the item's list (position 0 = the main chest). */
    public static synchronized void moveChest(String itemId, int from, int to) {
        Entry e = get(itemId);
        if (e == null) return;
        e.normalize();
        if (from < 0 || from >= e.chests.size() || to < 0 || to >= e.chests.size()) return;
        e.chests.add(to, e.chests.remove(from));
        e.chest = e.chests.get(0);
    }

    public static synchronized void setShop(String itemId, ShopSource shop) {
        Entry e = getOrCreate(itemId);
        e.shop = shop;
        e.active = Kind.SHOP;
    }

    public static synchronized void setActive(String itemId, Kind kind) {
        Entry e = get(itemId);
        if (e != null) e.active = kind;
    }

    // ---- spend limit ----

    public static synchronized double spent() {
        return spent;
    }

    /** True if spending amount more stays within limit (limit 0 = buying disabled). */
    public static boolean canSpend(double amount, double limit) {
        return limit > 0 && spent() + amount <= limit + 1e-9;
    }

    public static synchronized void addSpent(double amount) {
        if (amount > 0) spent += amount;
        saveQuietly();
    }

    public static synchronized void resetSpent() {
        spent = 0;
        saveQuietly();
    }

    // ---- persistence ----

    public static synchronized void load(Path f) throws IOException {
        file = f;
        ENTRIES.clear();
        spent = 0;
        if (!Files.exists(f)) return;
        try {
            Data d = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), Data.class);
            if (d == null) return;
            spent = d.spent;
            if (d.items != null) {
                for (Entry e : d.items) {
                    if (e == null || e.itemId == null) continue;
                    e.normalize();
                    ENTRIES.put(e.itemId, e);
                }
            }
        } catch (JsonParseException e) {
            throw new IOException("Broken " + f.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public static synchronized void save() throws IOException {
        if (file == null) return;
        Data d = new Data();
        d.spent = spent;
        for (Entry e : ENTRIES.values()) e.normalize();
        d.items = new ArrayList<>(ENTRIES.values());
        AtomicFiles.write(file, GSON.toJson(d));
    }

    public static synchronized void saveQuietly() {
        try {
            save();
        } catch (IOException ignored) {
        }
    }
}
