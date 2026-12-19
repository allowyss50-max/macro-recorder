package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.config.ConfigInit;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.config.SetupRecorder;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where each item is fetched from when it runs out. Per item: record a chest or a /shop purchase
 * (the screen closes, 3 s countdown over the hotbar, then the player shows it), choose which of the
 * two is used, or remove the item. Bottom: total /shop spend limit and what was spent so far.
 */
public class ItemSourcesScreen extends Screen {
    private final Screen parent;
    private final Map<String, Integer> rowY = new HashMap<>();
    private EditBox itemBox;
    private EditBox limitBox;
    private String limitText;
    private String confirmRemove = "";
    private String message = "";
    private int messageColor = Ui.GREY;
    private int page;

    public ItemSourcesScreen(Screen parent) {
        super(Component.literal("Item sources"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - 121) / Ui.ROW);
    }

    private int pages(int n) {
        return Math.max(1, (n + perPage() - 1) / perPage());
    }

    private int nameW = 136;

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        rowY.clear();
        int L = rowLeft(), R = L + rowW();
        boolean small = Ui.narrow(width);
        int top = Ui.HEADER + 8;
        int addW = small ? 44 : 60, heldW = small ? 56 : 80;

        String keep = itemBox == null ? Ui.heldItemId() : itemBox.getValue();
        itemBox = new EditBox(font, L + 23, top + 1, R - 4 - heldW - 4 - addW - 6 - (L + 23), 18, Component.literal("Item id"));
        itemBox.setMaxLength(100);
        itemBox.setValue(keep);
        itemBox.setHint(Component.literal("item, e.g. cobblestone"));
        addRenderableWidget(Ui.tip(itemBox, "The item's name, like cobblestone or oak_planks. Tip: hold the item and click \"Held item\"."));
        addRenderableWidget(Ui.button("✚ Add", R - 4 - heldW - 4 - addW, top, addW,
                "Add this item to the list. Then tell the mod where to get more of it.", b -> add(itemBox.getValue())));
        addRenderableWidget(Ui.button(small ? "✋ Held" : "✋ Held item", R - 4 - heldW, top, heldW,
                "Fill in the item you are holding in your hand.", b -> itemBox.setValue(Ui.heldItemId())));

        List<ItemSources.Entry> all = ItemSources.all();
        page = Math.min(page, pages(all.size()) - 1);
        int y = top + 30;
        int from = page * perPage();
        for (int i = from; i < Math.min(all.size(), from + perPage()); i++) {
            ItemSources.Entry e = all.get(i);
            String id = e.itemId;
            rowY.put(id, y);
            int nChests = e.chests == null ? 0 : e.chests.size();
            Ui.RowLayout r = new Ui.RowLayout(L + 20, R - 2);
            boolean sure = id.equals(confirmRemove);
            addRenderableWidget(Ui.button(sure ? "?" : "✖", r.take(20), y, 20,
                    sure ? "Click again to remove this item." : "Remove this item from the list (click twice).",
                    b -> remove(id)));
            ItemSources.Kind k = e.activeKind();
            int uw = small ? 62 : 70;
            addRenderableWidget(Ui.button(k == null ? "Use: -" : k == ItemSources.Kind.CHEST ? "Use: chest" : "Use: shop",
                    r.take(uw), y, uw, "Which one the mod uses. Click to switch (needs both a chest and a shop).",
                    b -> toggle(e)));
            int sw = small ? 46 : 56;
            addRenderableWidget(Ui.button(e.shop != null ? "Shop ✔" : "Shop…", r.take(sw), y, sw,
                    e.shop != null ? "Buying from /shop is set. Click to show it again (the old way is replaced)."
                            : "Show the mod how you buy this item: the screen closes, then use /shop and buy it once.",
                    b -> record(id, ItemSources.Kind.SHOP)));
            int chw = small ? 50 : 62;
            addRenderableWidget(Ui.button(nChests == 0 ? "Chest…" : (small ? "Chest ×" : "Chests: ") + nChests, r.take(chw), y, chw,
                    nChests == 0 ? "Show the mod a chest that has this item. The screen closes, then open that chest."
                            : "See, move or add the chests for this item.", b -> {
                if (nChests == 0) record(id, ItemSources.Kind.CHEST);
                else if (applyLimit()) minecraft.gui.setScreen(new ChestListScreen(this, id));
            }));
            nameW = r.textW();
            y += Ui.ROW;
        }

        int by = Ui.footerY(height);
        if (pages(all.size()) > 1) {
            addRenderableWidget(Ui.button("<", L, by - 52, 20, "Previous page", b -> {
                page = (page + pages(ItemSources.all().size()) - 1) % pages(ItemSources.all().size());
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", R - 20, by - 52, 20, "Next page", b -> {
                page = (page + 1) % pages(ItemSources.all().size());
                rebuildWidgets();
            }));
        }
        if (limitText == null) limitText = fmt(Settings.shopSpendLimit);
        limitBox = new EditBox(font, L + 70, by - 25, small ? 56 : 78, 18, Component.literal("Spend limit"));
        limitBox.setValue(limitText);
        limitBox.setResponder(v -> limitText = v);
        addRenderableWidget(Ui.tip(limitBox, "The most money the mod may spend on /shop in total. 0 = it never buys."));
        int rw = small ? 70 : 92;
        addRenderableWidget(Ui.button(small ? "↺ Reset" : "↺ Reset spent", R - 2 - rw, by - 26, rw,
                "Set \"spent so far\" back to 0, so the mod may spend up to the limit again.", b -> {
            ItemSources.resetSpent();
            show("Spent so far is back to 0.", Ui.GREY);
        }));
        addRenderableWidget(Ui.button("✔ Done", width / 2 - 75, by, 150, "Save and go back.", b -> {
            if (applyLimit()) onClose();
        }));
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? Long.toString((long) d) : Double.toString(d);
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private void add(String raw) {
        String id = normalize(raw);
        if (id.isEmpty()) {
            show("Type an item name first, or hold the item and click \"Held item\".", Ui.RED);
            return;
        }
        if (!exists(id)) {
            show("There is no item called \"" + raw.trim() + "\". Check the spelling, or hold it and click \"Held item\".", Ui.RED);
            return;
        }
        ItemSources.getOrCreate(id);
        save();
        show("Added " + Ui.itemName(id) + ". Now click Chest… or Shop… to show where it comes from.", Ui.GREEN);
        rebuildWidgets();
    }

    private void record(String id, ItemSources.Kind kind) {
        if (!applyLimit()) return;
        Screen back = parent;
        SetupRecorder.start(minecraft, id, kind, () -> minecraft.gui.setScreen(new ItemSourcesScreen(back)));
    }

    private void toggle(ItemSources.Entry e) {
        if (e.chest == null || e.shop == null) {
            show("To switch, " + Ui.itemName(e.itemId) + " needs both a chest and a shop set up.", Ui.GREY);
            return;
        }
        ItemSources.setActive(e.itemId, e.activeKind() == ItemSources.Kind.CHEST ? ItemSources.Kind.SHOP
                : ItemSources.Kind.CHEST);
        save();
        rebuildWidgets();
    }

    private void remove(String id) {
        if (!id.equals(confirmRemove)) {
            confirmRemove = id;
            rebuildWidgets();
            return;
        }
        confirmRemove = "";
        ItemSources.remove(id);
        save();
        show("Removed " + Ui.itemName(id) + ".", Ui.GREY);
        rebuildWidgets();
    }

    private void save() {
        try {
            ItemSources.save();
        } catch (Exception e) {
            show("Could not save the item list: " + e.getMessage(), Ui.RED);
        }
    }

    private boolean applyLimit() {
        try {
            double v = Double.parseDouble(limitText == null ? "0" : limitText.trim());
            if (v < 0) throw new NumberFormatException();
            if (v != Settings.shopSpendLimit) {
                Settings.shopSpendLimit = v;
                ConfigInit.saveSettings();
            }
            return true;
        } catch (NumberFormatException e) {
            show("The /shop limit must be a number, 0 or more (like 500).", Ui.RED);
            return false;
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int L = rowLeft(), R = L + rowW();
        int i = 0;
        for (Integer y : rowY.values()) Ui.row(g, L, y - 2, R, y + 22, i++, false);
        int by = Ui.footerY(height);
        Ui.card(g, L, by - 30, R - L, 26, 0x40FFC84A, 0x60FFC84A);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⚒", "Item sources",
                "Where to get more of an item: a chest or /shop.");
        int L = rowLeft();
        Ui.itemIcon(g, itemBox == null ? "" : normalize(itemBox.getValue()), L + 4, Ui.HEADER + 9);
        if (rowY.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 38, "⚒", "No items yet",
                    "Type an item (or hold it and click Held), then Add.");
        }
        for (Map.Entry<String, Integer> e : rowY.entrySet()) {
            int y = e.getValue();
            Ui.itemIcon(g, e.getKey(), L + 4, y + 2);
            g.text(font, Ui.fit(font, Ui.itemName(e.getKey()), nameW), L + 24, y + 6, Ui.WHITE);
        }
        int by = Ui.footerY(height);
        g.text(font, "/shop limit", L + 6, by - 20, Ui.GOLD);
        int sx = L + 70 + (Ui.narrow(width) ? 56 : 78) + 6;
        g.text(font, Ui.fit(font, "spent " + fmt(ItemSources.spent()), Math.max(0, L + rowW() - 6 - (Ui.narrow(width) ? 70 : 92) - sx)),
                sx, by - 20, Ui.GREY);
        Ui.message(g, font, message, messageColor, cx, by - 46, width - 20);
    }

    /** "Oak  Planks" -> "minecraft:oak_planks". */
    static String normalize(String raw) {
        String id = raw == null ? "" : raw.trim().toLowerCase().replaceAll("\\s+", "_");
        return id.isEmpty() || id.contains(":") ? id : "minecraft:" + id;
    }

    /** True if the game knows this item (a typo would make a row that never matches anything). */
    static boolean exists(String id) {
        try {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id));
            return item != null && item != net.minecraft.world.item.Items.AIR;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
