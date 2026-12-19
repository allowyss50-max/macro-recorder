package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.homes.Home;
import dev.buildingmod.macro.homes.HomeStore;
import dev.buildingmod.macro.homes.HomesInit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Saved homes (teleport spots). A green bed = saved, a white bed = the "new home" row that is not
 * set yet. "Set again" re-records a home under the same name, so its spot can be changed any time.
 */
public class HomesScreen extends Screen {
    private final Screen parent;
    private final List<Home> homes = new ArrayList<>();
    private final List<Integer> rowY = new ArrayList<>();
    private EditBox nameBox;
    private String nameText = "";
    private String confirmDelete = "";
    private String message = "";
    private int messageColor = Ui.GREY;
    private int page;

    public HomesScreen(Screen parent) {
        super(Component.literal("Homes"));
        this.parent = parent;
    }

    private static HomeStore store() {
        return HomesInit.store();
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 76) / Ui.ROW);
    }

    private int pages() {
        return Math.max(1, (homes.size() + perPage() - 1) / perPage());
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private int textW = 200;

    private int rowW() {
        return Ui.contentW(width, 390);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        homes.clear();
        rowY.clear();
        if (store() != null) homes.addAll(store().all());
        int L = rowLeft(), R = L + rowW();
        boolean small = Ui.narrow(width);
        int y = Ui.HEADER + 8;

        // the "new home" row (white bed)
        int newW = small ? 76 : 110;
        nameBox = new EditBox(font, L + 50, y + 1, R - 4 - newW - 6 - (L + 50), 18, Component.literal("Home name"));
        nameBox.setMaxLength(40);
        nameBox.setValue(nameText);
        nameBox.setHint(Component.literal("name, e.g. base (optional)"));
        nameBox.setResponder(v -> nameText = v);
        addRenderableWidget(Ui.tip(nameBox, "A name for the new home. Leave empty to use the name from your /home command."));
        addRenderableWidget(Ui.button(small ? "✚ New home" : "✚ Set a new home", R - 4 - newW, y, newW,
                "Closes this screen. After 3 seconds, teleport to your home the way you normally do "
                        + "(type the command or click in the menu). The mod watches and remembers it.",
                b -> record(nameText)));

        y += 30;
        page = Math.min(page, pages() - 1);
        int from = page * perPage();
        for (int i = from; i < Math.min(homes.size(), from + perPage()); i++) {
            Home h = homes.get(i);
            rowY.add(y);
            Ui.RowLayout r = new Ui.RowLayout(L, R - 2);
            boolean sure = h.name().equals(confirmDelete);
            int dw = small ? 22 : 50;
            addRenderableWidget(Ui.button(sure ? (small ? "✖?" : "Sure?") : (small ? "✖" : "Delete"), r.take(dw), y, dw,
                    sure ? "Click again to delete this home for good." : "Forget this home. You will be asked to click twice.",
                    b -> delete(h.name())));
            int aw = small ? 56 : 70;
            addRenderableWidget(Ui.button("Set again", r.take(aw), y, aw,
                    "Record this home again, for example after you moved it. The old spot is replaced.",
                    b -> record(h.name())));
            textW = r.textW();
            y += Ui.ROW;
        }

        int by = Ui.footerY(height);
        if (pages() > 1) {
            addRenderableWidget(Ui.button("<", L, by - 26, 20, "Previous page", b -> {
                page = (page + pages() - 1) % pages();
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", R - 20, by - 26, 20, "Next page", b -> {
                page = (page + 1) % pages();
                rebuildWidgets();
            }));
        }
        addRenderableWidget(Ui.button("✔ Done", width / 2 - 75, by, 150, "Go back.", b -> onClose()));
    }

    private void record(String name) {
        if (HomesInit.recorder() == null) {
            show("Homes are not available: the homes part of the mod did not load.", Ui.RED);
            return;
        }
        if (minecraft.player == null) {
            show("Join a world or server first.", Ui.RED);
            return;
        }
        minecraft.gui.setScreen(null);
        HomesInit.recorder().start(minecraft, name == null || name.isBlank() ? null : name.trim());
    }

    private void delete(String name) {
        if (!name.equals(confirmDelete)) {
            confirmDelete = name;
            rebuildWidgets();
            return;
        }
        confirmDelete = "";
        try {
            store().remove(name);
            show("Deleted home \"" + name + "\".", Ui.GREY);
        } catch (Exception e) {
            show("Could not delete it: " + e.getMessage(), Ui.RED);
        }
        rebuildWidgets();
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
        Ui.card(g, L, Ui.HEADER + 6, R - L, 24, 0x40FFC84A, 0x60FFC84A);
        for (int i = 0; i < rowY.size(); i++) Ui.row(g, L, rowY.get(i) - 2, R, rowY.get(i) + 22, i, false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⌂", "Homes",
                "Teleport spots that make the trips faster.");
        int L = rowLeft();
        Ui.itemIcon(g, "minecraft:white_bed", L + 4, Ui.HEADER + 10);
        g.text(font, "New:", L + 22, Ui.HEADER + 14, Ui.GOLD);
        if (store() == null) {
            Ui.message(g, font, "Homes could not load. Restart the game; if it stays, send Claude the log.",
                    Ui.RED, cx, Ui.HEADER + 50, width - 20);
            return;
        }
        if (homes.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 40, "⌂", "No homes yet",
                    "Click \"New home\" above, then teleport home",
                    "the way you always do (or press " + Ui.key("key.macrorecorder.record_home") + " in game).");
        }
        int from = page * perPage();
        for (int r = 0; r < rowY.size(); r++) {
            Home h = homes.get(from + r);
            int y = rowY.get(r);
            Ui.itemIcon(g, "minecraft:green_bed", L + 4, y + 2);
            int room = textW - 20;
            String name = Ui.fit(font, h.name(), Math.max(40, room / 2));
            g.text(font, name, L + 24, y + 6, Ui.WHITE);
            String where = h.x() + " " + h.y() + " " + h.z() + "  " + dimensionName(h.dimension());
            int wx = L + 24 + font.width(name) + 8;
            g.text(font, Ui.fit(font, where, Math.max(0, L + 4 + textW - wx)), wx, y + 6, Ui.GREY);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }

    static String dimensionName(String dim) {
        if (dim == null) return "";
        return switch (dim) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> dim.replace("minecraft:", "");
        };
    }
}
