package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * "⛏ Special tools": the server's drills (break 3x3x3 or 5x5x5 around the block you mine) and instamine
 * tools. Hold the item and click "Add the item in my hand": the mod fills in its type and name, you pick
 * what it does. Each tool is one row with Edit / Delete.
 */
public class SpecialToolsScreen extends Screen {
    private final Screen parent;
    private final List<Integer> rowY = new ArrayList<>();
    private List<SpecialTool> tools = List.of();
    private int page;
    private String confirmDelete = "";
    private String message = "";
    private int messageColor = Ui.GREY;

    // editor (editing == -2: closed, -1: new tool, >= 0: that row)
    private int editing = -2;
    private String edItem = "";
    private String edMatch = "";
    private int edSize = 3;
    private boolean edInstamine;

    public SpecialToolsScreen(Screen parent) {
        super(Component.literal("Special tools"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 90) / Ui.ROW);
    }

    private int pages() {
        return Math.max(1, (tools.size() + perPage() - 1) / perPage());
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    @Override
    protected void init() {
        tools = SpecialTools.all();
        rowY.clear();
        int cx = width / 2;
        int y = Ui.HEADER + 8;
        if (editing != -2) {
            initEditor(cx, y);
            return;
        }

        int L = rowLeft(), R = L + rowW();
        boolean small = Ui.narrow(width);
        int addW = small ? 120 : 170;
        addRenderableWidget(Ui.button(small ? "✚ Add from hand" : "✚ Add the item in my hand", R - 4 - addW, y, addW,
                "Hold your drill or instamine tool, then click here. The mod reads its name and type; "
                        + "you only pick what it does.",
                b -> addFromHand()));
        y += 30;

        page = Math.min(page, pages() - 1);
        int from = page * perPage();
        for (int i = from; i < Math.min(tools.size(), from + perPage()); i++) {
            int idx = i;
            rowY.add(y);
            Ui.RowLayout r = new Ui.RowLayout(L, R - 2);
            int dw = small ? 22 : 56;
            int dx = r.take(dw);
            int ew = small ? 22 : 50;
            addRenderableWidget(Ui.button(small ? "✎" : "✎ Edit", r.take(ew), y, ew, "Edit: change what this tool does.",
                    b -> openEditor(idx)));
            textW = r.textW();
            boolean sure = confirmDelete.equals(String.valueOf(idx));
            addRenderableWidget(Ui.button(sure ? (small ? "✖?" : "Sure?") : (small ? "✖" : "Delete"), dx, y, dw,
                    sure ? "Click again to forget this tool." : "Forget this tool. You will be asked to click twice.",
                    b -> delete(idx)));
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
        Ui.Cols fc = Ui.cols(width, 2, 150);
        addRenderableWidget(Ui.button(Settings.useSpecialTools ? "Use them: ON" : "Use them: OFF", fc.x(0), by, fc.w(),
                "ON: the mod mines with these tools when it is safe. OFF: it never holds them "
                        + "(drills are still never used for normal mining).",
                b -> {
                    Settings.useSpecialTools = !Settings.useSpecialTools;
                    saveSettings();
                    rebuildWidgets();
                }));
        addRenderableWidget(Ui.button("✔ Done", fc.x(1), by, fc.w(), "Go back.", b -> onClose()));
    }

    private int textW = 200;

    private int rowW() {
        return Ui.contentW(width, 390);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    /** x of the editor's text boxes and buttons (labels are left of it). */
    private int fieldX() {
        return rowLeft() + 86;
    }

    private void initEditor(int cx, int y) {
        int fx = fieldX(), fw = Math.min(200, rowLeft() + rowW() - 8 - fx);
        EditBox item = new EditBox(font, fx + 20, y + 20, fw - 20, 18, Component.literal("Item"));
        item.setMaxLength(100);
        item.setValue(edItem);
        item.setHint(Component.literal("e.g. minecraft:diamond_pickaxe"));
        item.setResponder(v -> edItem = v.trim());
        addRenderableWidget(Ui.tip(item, "The kind of item the tool is made from. Empty = any item with the text below."));

        EditBox match = new EditBox(font, fx, y + 46, fw, 18, Component.literal("Name has"));
        match.setMaxLength(80);
        match.setValue(edMatch);
        match.setHint(Component.literal("e.g. Drill 3x3"));
        match.setResponder(v -> edMatch = v);
        addRenderableWidget(Ui.tip(match, "A word from the tool's name or description (lore), like \"Drill\" or \"5x5\". "
                + "Upper/lower case and colours don't matter. Empty = every item of the type above."));

        addRenderableWidget(Ui.button("Breaks: " + sizeText(edSize), fx, y + 74, fw,
                "Click to change: 1 block, a 3×3×3 cube or a 5×5×5 cube around the block you mine.",
                b -> {
                    edSize = edSize == 1 ? 3 : edSize == 3 ? 5 : 1;
                    rebuildWidgets();
                }));
        addRenderableWidget(Ui.button("Instamine: " + (edInstamine ? "yes" : "no"), fx, y + 100, fw,
                "Yes if this tool breaks blocks at once (no waiting).",
                b -> {
                    edInstamine = !edInstamine;
                    rebuildWidgets();
                }));

        int by = Ui.footerY(height);
        Ui.Cols fc = Ui.cols(width, 2, 150);
        addRenderableWidget(Ui.button("✔ Save", fc.x(0), by, fc.w(), "Save this tool.", b -> saveEditor()));
        addRenderableWidget(Ui.button("Cancel", fc.x(1), by, fc.w(), "Go back without saving.", b -> {
            editing = -2;
            rebuildWidgets();
        }));
    }

    static String sizeText(int size) {
        return size >= 5 ? "5×5×5 cube" : size >= 3 ? "3×3×3 cube" : "1 block";
    }

    private void addFromHand() {
        if (minecraft.player == null) {
            show("Join a world or server first, with the tool in your hand.", Ui.RED);
            return;
        }
        ItemStack held = minecraft.player.getInventory().getSelectedItem();
        if (held.isEmpty()) {
            show("Your hand is empty. Hold the drill or instamine tool, then click again.", Ui.RED);
            return;
        }
        SpecialTool known = SpecialTools.of(held);
        if (known != null) {
            int i = tools.indexOf(known);
            show("This item is already set up (" + known.kind() + "). You can change it here.", Ui.GREY);
            if (i >= 0) {
                openEditor(i);
                return;
            }
        }
        editing = -1;
        edItem = SpecialTools.itemId(held);
        edMatch = held.getHoverName().getString().replaceAll("§.", "").trim();
        String all = String.join(" ", SpecialTools.texts(held)).toLowerCase(java.util.Locale.ROOT);
        edSize = all.contains("5x5") || all.contains("5×5") ? 5 : all.contains("3x3") || all.contains("3×3") ? 3 : 1;
        edInstamine = all.contains("insta");
        show("Check the name and pick what it does, then Save.", Ui.GREY);
        rebuildWidgets();
    }

    private void openEditor(int i) {
        if (i < 0 || i >= tools.size()) return;
        SpecialTool t = tools.get(i);
        editing = i;
        edItem = t.itemId();
        edMatch = t.match();
        edSize = t.size();
        edInstamine = t.instamine();
        rebuildWidgets();
    }

    private void saveEditor() {
        if (edItem.isEmpty() && edMatch.isBlank()) {
            show("Fill in the item type or a word from its name, or the mod can't recognise the tool.", Ui.RED);
            return;
        }
        if (edSize == 1 && !edInstamine) {
            show("Pick a cube size or Instamine: yes, or it is just a normal tool.", Ui.RED);
            return;
        }
        SpecialTool t = new SpecialTool(edItem, edMatch, edSize, edInstamine);
        if (editing >= 0) SpecialTools.set(editing, t);
        else SpecialTools.add(t);
        editing = -2;
        show("Saved: " + t.kind() + ". The mod uses it only where nothing of the build or the land around it gets hit.",
                Ui.GREEN);
        rebuildWidgets();
    }

    private void delete(int i) {
        if (!confirmDelete.equals(String.valueOf(i))) {
            confirmDelete = String.valueOf(i);
            rebuildWidgets();
            return;
        }
        confirmDelete = "";
        SpecialTools.remove(i);
        show("Tool forgotten.", Ui.GREY);
        rebuildWidgets();
    }

    private static void saveSettings() {
        try {
            dev.buildingmod.macro.config.ConfigInit.saveSettings();
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    @Override
    public void onClose() {
        if (editing != -2) {
            editing = -2;
            rebuildWidgets();
            return;
        }
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int L = rowLeft(), R = L + rowW();
        if (editing != -2) {
            Ui.panel(g, L, Ui.HEADER + 6, R, Ui.HEADER + 136);
            return;
        }
        Ui.card(g, L, Ui.HEADER + 6, R - L, 24, 0x40FFC84A, 0x60FFC84A);
        for (int i = 0; i < rowY.size(); i++) Ui.row(g, L, rowY.get(i) - 2, R, rowY.get(i) + 22, i, false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⛏", "Special tools",
                "Drills (3×3×3, 5×5×5) and instant-break tools.");
        int y = Ui.HEADER + 8;
        if (editing != -2) {
            int L = rowLeft() + 8, fx = fieldX();
            g.text(font, editing >= 0 ? "Change tool" : "New tool", L, y + 2, Ui.GOLD);
            g.text(font, "Item type:", L, y + 25, Ui.GREY);
            Ui.itemIcon(g, edItem, fx, y + 21);
            g.text(font, "Name has:", L, y + 51, Ui.GREY);
            g.text(font, "What it does:", L, y + 80, Ui.GREY);
            g.text(font, "Speed:", L, y + 106, Ui.GREY);
            Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
            return;
        }

        // the "in my hand" row
        ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getInventory().getSelectedItem();
        int L = rowLeft();
        if (!held.isEmpty()) g.item(held, L + 4, y + 2);
        SpecialTool heldTool = SpecialTools.of(held);
        String hand = held.isEmpty() ? "Hand: empty"
                : "Hand: " + (heldTool == null ? "not a special tool" : heldTool.kind());
        g.text(font, Ui.fit(font, hand, rowW() - (Ui.narrow(width) ? 120 : 170) - 32), L + 24, y + 6, heldTool == null ? Ui.GREY : Ui.GREEN);

        if (tools.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 40, "⛏", "No special tools yet",
                    "Hold your drill and click \"Add\" above.");
        }
        int from = page * perPage();
        for (int r = 0; r < rowY.size(); r++) {
            SpecialTool t = tools.get(from + r);
            int ry = rowY.get(r);
            Ui.itemIcon(g, t.itemId().isEmpty() ? "minecraft:diamond_pickaxe" : t.itemId(), L + 4, ry + 2);
            g.text(font, Ui.fit(font, t.kind(), textW - 20), L + 24, ry + 1, t.isArea() ? Ui.GOLD : Ui.AQUA);
            String what = t.match().isEmpty() ? "every " + Ui.itemName(t.itemId()) : "name has \"" + t.match() + "\"";
            g.text(font, Ui.fit(font, what, textW - 20), L + 24, ry + 11, Ui.GREY);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        String help = message.isEmpty()
                ? "ℹ Drills are only used where nothing important breaks (never your build or chests)."
                : message;
        Ui.message(g, font, help, message.isEmpty() ? Ui.GREY : messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
