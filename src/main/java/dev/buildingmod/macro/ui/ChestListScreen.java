package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.config.SetupRecorder;
import dev.buildingmod.macro.materials.ChestContents;
import dev.buildingmod.macro.materials.MaterialPlannerImpl;
import dev.buildingmod.macro.materials.MaterialsInit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * All chests for one item: add another, move one to a new spot (record it again), make one the
 * main chest (★, used first), remove one, and see how many were inside last time.
 */
public class ChestListScreen extends Screen {
    private final Screen parent;
    private final String itemId;
    private int confirmRemove = -1;
    private String message = "";
    private int messageColor = Ui.GREY;

    public ChestListScreen(Screen parent, String itemId) {
        super(Component.literal("Chests for " + Ui.itemName(itemId)));
        this.parent = parent;
        this.itemId = itemId;
    }

    /** Opens the list with a message on it (after a chest was moved). */
    private ChestListScreen withMessage(String text, int color) {
        message = text;
        messageColor = color;
        return this;
    }

    private List<ItemSources.ChestSource> chests() {
        ItemSources.Entry e = ItemSources.get(itemId);
        return e == null || e.chests == null ? List.of() : e.chests;
    }

    private int max() {
        return Math.max(1, (height - Ui.HEADER - Ui.FOOTER - 50) / Ui.ROW);
    }

    private int textW = 200;

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int L = rowLeft(), R = L + rowW();
        boolean small = Ui.narrow(width);
        List<ItemSources.ChestSource> list = chests();
        int y = Ui.HEADER + 8;
        Screen back = parent;
        for (int i = 0; i < Math.min(list.size(), max()); i++) {
            int idx = i;
            Ui.RowLayout r = new Ui.RowLayout(L, R - 2);
            int remW = small ? 22 : 56;
            int remX = r.take(remW);
            int moveW = small ? 44 : 56;
            int moveX = r.take(moveW);
            int starX = r.take(20);
            textW = r.textW();
            if (i > 0) {
                addRenderableWidget(Ui.button("★", starX, y, 20,
                        "Make this the main chest: the mod goes here first.", b -> {
                            ItemSources.moveChest(itemId, idx, 0);
                            ItemSources.saveQuietly();
                            rebuildWidgets();
                        }));
            }
            addRenderableWidget(Ui.button("↔ Move", moveX, y, moveW,
                    "Moved this chest? Click, then open the chest at its new spot. It replaces this one.",
                    b -> {
                        int before = chests().size();
                        ItemSources.Entry entry = ItemSources.get(itemId);
                        // recording a chest switches "Use:" to chest; moving one must keep the player's choice
                        ItemSources.Kind use = entry == null ? null : entry.activeKind();
                        SetupRecorder.start(minecraft, itemId, ItemSources.Kind.CHEST, () -> {
                            List<ItemSources.ChestSource> now = chests();
                            ChestListScreen next = new ChestListScreen(back, itemId);
                            if (use != null) {
                                ItemSources.setActive(itemId, use);
                                ItemSources.saveQuietly();
                            }
                            if (now.size() > before && idx < before) {
                                ItemSources.removeChest(itemId, idx);
                                ItemSources.moveChest(itemId, chests().size() - 1, idx);
                                ItemSources.saveQuietly();
                                next.withMessage("Chest moved to its new spot.", Ui.GREEN);
                            } else {
                                next.withMessage("That chest is already in the list, so nothing changed.", Ui.GREY);
                            }
                            minecraft.gui.setScreen(next);
                        });
                    }));
            boolean sure = i == confirmRemove;
            addRenderableWidget(Ui.button(sure ? (small ? "✖?" : "Sure?") : (small ? "✖" : "Remove"), remX, y, remW,
                    sure ? "Click again to remove it." : "Stop using this chest. You will be asked to click twice.", b -> {
                        if (confirmRemove != idx) {
                            confirmRemove = idx;
                        } else {
                            confirmRemove = -1;
                            ItemSources.removeChest(itemId, idx);
                            ItemSources.saveQuietly();
                        }
                        rebuildWidgets();
                    }));
            y += Ui.ROW;
        }
        int by = Ui.footerY(height);
        Ui.Cols fc = Ui.cols(width, 2, 150);
        addRenderableWidget(Ui.button("✚ Add a chest", fc.x(0), by, fc.w(),
                "Closes this screen. After 3 seconds, walk to a chest with this item and open it.",
                b -> SetupRecorder.start(minecraft, itemId, ItemSources.Kind.CHEST,
                        () -> minecraft.gui.setScreen(new ChestListScreen(back, itemId)))));
        addRenderableWidget(Ui.button("✔ Back", fc.x(1), by, fc.w(), "Go back to the item list.", b -> onClose()));
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int y = Ui.HEADER + 8;
        for (int i = 0; i < Math.min(chests().size(), max()); i++) {
            Ui.row(g, rowLeft(), y - 2, rowLeft() + rowW(), y + 22, i, i == 0);
            y += Ui.ROW;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "", "Chests for " + Ui.itemName(itemId),
                "★ = used first. When it is empty, the next one.");
        Ui.itemIcon(g, itemId, cx - font.width("Chests for " + Ui.itemName(itemId)) / 2 - 20, 3);
        List<ItemSources.ChestSource> list = chests();
        if (list.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "▣", "No chests yet",
                    "Click \"Add a chest\", then open the chest you filled.");
        }
        MaterialPlannerImpl planner = MaterialsInit.planner();
        int y = Ui.HEADER + 8;
        for (int i = 0; i < Math.min(list.size(), max()); i++) {
            ItemSources.ChestSource c = list.get(i);
            ChestContents.Snapshot s = planner == null ? null : planner.seen(c);
            String inside = s == null ? "not opened yet" : s.items().getOrDefault(itemId, 0) + " inside";
            int L = rowLeft();
            Ui.itemIcon(g, "minecraft:chest", L + 6, y + 2);
            int insideW = font.width(inside);
            int end = L + 4 + textW;
            g.text(font, inside, end - insideW, y + 6, s == null ? Ui.GREY : Ui.GREEN);
            String where = (i == 0 ? "★ " : "") + c.x() + " " + c.y() + " " + c.z() + "  "
                    + HomesScreen.dimensionName(c.dimension());
            g.text(font, Ui.fit(font, where, Math.max(0, end - insideW - 8 - (L + 26))), L + 26, y + 6,
                    i == 0 ? Ui.GOLD : Ui.WHITE);
            y += Ui.ROW;
        }
        if (list.size() > max()) g.centeredText(font, "+" + (list.size() - max()) + " more", cx, y + 4, Ui.GREY);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 16, width - 20);
    }
}
