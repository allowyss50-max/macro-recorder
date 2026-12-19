package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.materials.MaterialMath;
import dev.buildingmod.macro.materials.MaterialPlannerImpl;
import dev.buildingmod.macro.materials.MaterialsInit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dry run of the selected program: per item how many are needed (blocks already in place excluded),
 * how many are collected (inventory + last-seen source chests) and how many are missing.
 * Start warns first when something is missing; a second click starts anyway.
 */
public class DryRunScreen extends Screen {
    private final Screen parent;
    private final List<MaterialMath.Row> rows = new ArrayList<>();
    private MacroProgram program;
    private boolean confirmStart;
    private String message = "";
    private int messageColor = Ui.GREY;
    private int page;

    /** Creative mode when the list was made: blocks come from the creative inventory. */
    private boolean creative;

    public DryRunScreen(Screen parent) {
        super(Component.literal("Check materials"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 92) / 18);
    }

    private int pages() {
        return Math.max(1, (rows.size() + perPage() - 1) / perPage());
    }

    private void compute() {
        rows.clear();
        program = Services.selected;
        MaterialPlannerImpl planner = MaterialsInit.planner();
        if (program == null || planner == null) return;
        MaterialsInit.save();
        Map<String, Integer> required = planner.required(minecraft, program);
        creative = dev.buildingmod.macro.inventory.CreativeSupply.active(minecraft);
        // Creative: every block comes from the creative inventory, so all of it counts as "have".
        Map<String, Integer> have = creative ? required : planner.inventory(minecraft);
        rows.addAll(MaterialMath.rows(required, have, creative ? Map.of() : planner.inChests()));
    }

    private int rowW() {
        return Ui.contentW(width, 408);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        compute();
        int cx = width / 2;
        int by = Ui.footerY(height);
        page = Math.min(page, pages() - 1);
        if (pages() > 1) {
            addRenderableWidget(Ui.button("<", rowLeft(), by - 26, 20, "Previous page", b -> {
                page = (page + pages() - 1) % pages();
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", rowLeft() + rowW() - 20, by - 26, 20, "Next page", b -> {
                page = (page + 1) % pages();
                rebuildWidgets();
            }));
        }
        Ui.Cols fc = Ui.cols(width, 4, 100);
        boolean small = Ui.narrow(width);
        if (program == null) {
            addRenderableWidget(Ui.button(small ? "☰ Recordings" : "☰ My recordings", fc.x(0), by, fc.w(),
                    "Pick a recording first: click Select next to it.", b ->
                    minecraft.gui.setScreen(new LibraryScreen(this))));
        } else {
            addRenderableWidget(Ui.button(confirmStart ? (small ? "▶ Go anyway" : "▶ Start anyway") : "▶ Start", fc.x(0), by, fc.w(),
                    confirmStart ? "Start even though items are missing. It stops when it runs out."
                            : "Close this and start building the selected recording.", b -> start()));
        }
        addRenderableWidget(Ui.button(small ? "⚒ Sources" : "⚒ Item sources", fc.x(1), by, fc.w(),
                "Tell the mod where to get more of the missing items.", b ->
                minecraft.gui.setScreen(new ItemSourcesScreen(this))));
        addRenderableWidget(Ui.button("↻ Refresh", fc.x(2), by, fc.w(), "Count again (for example after you filled a chest).", b -> {
            confirmStart = false;
            message = "";
            rebuildWidgets();
        }));
        addRenderableWidget(Ui.button("Back", fc.x(3), by, fc.w(), "Go back.", b -> onClose()));
    }

    private void start() {
        if (Services.executor == null) {
            show("Can't start: the building part of the mod did not load. Restart the game.", Ui.RED);
            return;
        }
        if (Services.executor.isRunning()) {
            show("Something is already running. Stop it first with " + Ui.key("key.macrorecorder.stop") + ".", Ui.RED);
            return;
        }
        int missing = MaterialMath.totalMissing(rows);
        if (missing > 0 && !confirmStart) {
            confirmStart = true;
            show(missing + " items are missing. It will stop when they run out and no chest or shop has more. "
                    + "Click Start anyway to go.", Ui.RED);
            rebuildWidgets();
            return;
        }
        MacroProgram p = program;
        minecraft.gui.setScreen(null);
        Services.executor.start(minecraft, p);
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        if (program == null || rows.isEmpty()) return;
        int cx = width / 2;
        int y = Ui.HEADER + 34;
        int from = page * perPage();
        for (int i = from; i < Math.min(rows.size(), from + perPage()); i++) {
            Ui.row(g, rowLeft(), y - 1, rowLeft() + rowW(), y + 17, i, false);
            y += 18;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "✔", "Check materials",
                "Which items you have and which are missing.");
        if (program == null) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "✔", "No recording is picked yet",
                    "Open My recordings and click Select next to the one you want.");
            return;
        }
        int needed = 0;
        for (MaterialMath.Row r : rows) needed += r.needed();
        int missing = MaterialMath.totalMissing(rows);
        String sum = needed + " needed, " + (creative ? "creative mode: taken from the creative inventory"
                : missing == 0 ? "you have them all!" : missing + " still missing");
        String head = "\"" + Ui.friendlyName(program.name()) + "\" ×" + program.repetitions() + ":  ";
        g.centeredText(font, Ui.fit(font, head, Math.max(40, rowW() - font.width(sum) - 8)) + sum, cx,
                Ui.HEADER + 6, missing == 0 ? Ui.GREEN : Ui.RED);
        if (rows.isEmpty()) {
            boolean keysOnly = program.segments() == null || program.segments().isEmpty();
            Ui.empty(g, font, width, Ui.HEADER + 24, keysOnly ? "⌨" : "✔",
                    keysOnly ? "No blocks to count" : "Nothing to place",
                    keysOnly ? "This recording only has key presses." : "Everything is already built.");
        } else {
            int y = Ui.HEADER + 20;
            int L = rowLeft(), W = rowW();
            int needX = L + W * 42 / 100, haveX = L + W * 54 / 100, missX = L + W - 44;
            g.text(font, "Item", L + 22, y, Ui.GOLD);
            g.text(font, "Need", needX, y, Ui.GOLD);
            g.text(font, Ui.narrow(width) ? "Have" : "Have (bag + chests)", haveX, y, Ui.GOLD);
            g.text(font, "Missing", missX, y, Ui.GOLD);
            y += 14;
            int from = page * perPage();
            for (int i = from; i < Math.min(rows.size(), from + perPage()); i++) {
                MaterialMath.Row r = rows.get(i);
                int color = r.missing() > 0 ? Ui.RED : Ui.GREEN;
                Ui.itemIcon(g, r.itemId(), L + 3, y);
                g.text(font, Ui.fit(font, Ui.itemName(r.itemId()), needX - L - 26), L + 22, y + 5, Ui.WHITE);
                g.text(font, Integer.toString(r.needed()), needX, y + 5, Ui.WHITE);
                g.text(font, Ui.fit(font, r.collected() + "  (" + r.inInventory() + " + " + r.inChests() + ")", missX - haveX - 4),
                        haveX, y + 5, color);
                g.text(font, r.missing() == 0 ? "✔" : Integer.toString(r.missing()), missX, y + 5, color);
                y += 18;
            }
        }
        int by = Ui.footerY(height);
        if (!rows.isEmpty()) {
            g.centeredText(font, Ui.fit(font, "Chest counts are from when you last opened them.", width - 16), cx, by - 40, Ui.DIM);
        }
        Ui.pageLabel(g, font, page, pages(), cx, by - 20);
        Ui.message(g, font, message, messageColor, cx, by - 56, width - 20);
    }
}
