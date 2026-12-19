package dev.buildingmod.macro.queue;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The task queue: what runs now, and what runs after it, top first.
 * Per row: up / down, repetitions - / +, Remove. Bottom: add the selected program, add from the
 * library, start the queue (when nothing is running), clear (click twice), done.
 */
public class QueueScreen extends Screen {
    static final int WHITE = Ui.WHITE;
    static final int GREY = Ui.GREY;
    static final int GREEN = Ui.GREEN;
    static final int RED = Ui.RED;
    static final int ROW = Ui.ROW;

    private final Screen parent;
    private final List<Integer> rowY = new ArrayList<>();
    private int page;
    private boolean confirmClear;
    private String message = "";
    private int messageColor = GREY;

    public QueueScreen(Screen parent) {
        super(Component.literal("Task queue"));
        this.parent = parent;
    }

    static Button button(String label, int x, int y, int w, String tip, Button.OnPress onPress) {
        return Ui.button(label, x, y, w, tip, onPress);
    }

    private static FileTaskQueue queue() {
        return QueueInit.queue();
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 76) / ROW);
    }

    private int pages() {
        FileTaskQueue q = queue();
        int n = q == null ? 0 : q.size();
        return Math.max(1, (n + perPage() - 1) / perPage());
    }

    void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private int nameW = 170;
    private int repsX;

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        rowY.clear();
        FileTaskQueue q = queue();
        int cx = width / 2;
        int by = Ui.footerY(height);
        if (q != null) {
            List<MacroProgram> items = q.list();
            page = Math.min(page, pages() - 1);
            int y = Ui.HEADER + 30;
            int from = page * perPage();
            for (int i = from; i < Math.min(items.size(), from + perPage()); i++) {
                final int idx = i;
                rowY.add(y);
                Ui.RowLayout r = new Ui.RowLayout(rowLeft(), rowLeft() + rowW() - 2);
                addRenderableWidget(button("✖", r.take(20), y, 20, "Take it out of the queue.", b -> remove(idx)));
                r.gap(4);
                addRenderableWidget(button("+", r.take(16), y, 16, "Run it one time more.", b -> changeReps(idx, +1)));
                repsX = r.take(26) + 13;
                addRenderableWidget(button("-", r.take(16), y, 16, "Run it one time less.", b -> changeReps(idx, -1)));
                r.gap(4);
                addRenderableWidget(button("▼", r.take(20), y, 20, "Move down: runs later.", b -> move(idx, idx + 1)))
                        .active = idx < items.size() - 1;
                addRenderableWidget(button("▲", r.take(20), y, 20, "Move up: runs earlier.", b -> move(idx, idx - 1))).active = idx > 0;
                nameW = r.textW();
                y += ROW;
            }
            if (pages() > 1) {
                addRenderableWidget(button("<", rowLeft(), by - 26, 20, "Previous page", b -> {
                    page = (page + pages() - 1) % pages();
                    rebuildWidgets();
                }));
                addRenderableWidget(button(">", rowLeft() + rowW() - 20, by - 26, 20, "Next page", b -> {
                    page = (page + 1) % pages();
                    rebuildWidgets();
                }));
            }
        }
        Ui.Cols fc = Ui.cols(8, width - 16, 6, 74, 2);
        boolean small = fc.w() < 60;
        addRenderableWidget(button(small ? "✚ Picked" : "✚ Selected", fc.x(0), by, fc.w(),
                "Add the selected recording (the one with ▶ in My recordings), at the spot it is placed now.",
                b -> addSelected()));
        addRenderableWidget(button(small ? "✚ List…" : "✚ From list…", fc.x(1), by, fc.w(),
                "Pick a saved recording and add it to the end of the queue.", b ->
                minecraft.gui.setScreen(new QueueLibraryScreen(this))));
        Executor ex = Services.executor;
        boolean canStart = q != null && q.size() > 0 && ex != null && !ex.isRunning();
        Button start = addRenderableWidget(button("▶ Start", fc.x(2), by, fc.w(),
                canStart ? "Close this and run the queue from the top."
                        : "Can't start now: the queue is empty, or something is already running.", b -> start()));
        start.active = canStart;
        addRenderableWidget(button("⏰ Later", fc.x(3), by, fc.w(),
                "Start the queue by itself at a time you pick (like 21:00), once or every day.", b ->
                minecraft.gui.setScreen(new ScheduleScreen(this))));
        addRenderableWidget(button(confirmClear ? "Sure?" : "✖ Clear", fc.x(4), by, fc.w(),
                confirmClear ? "Click again to empty the whole queue." : "Empty the whole queue (click twice).", b -> clear()));
        addRenderableWidget(button("✔ Done", fc.x(5), by, fc.w(), "Go back. The queue keeps running.", b -> onClose()));
    }

    private void move(int from, int to) {
        queue().move(from, to);
        rebuildWidgets();
    }

    private void changeReps(int idx, int delta) {
        List<MacroProgram> items = queue().list();
        if (idx >= items.size()) return;
        MacroProgram p = items.get(idx);
        int r = Math.max(1, Math.min(10_000, p.repetitions() + delta));
        queue().set(idx, ProgramCodec.withRepetitions(p, r));
    }

    private void remove(int idx) {
        queue().remove(idx);
        rebuildWidgets();
    }

    private void clear() {
        if (!confirmClear) {
            confirmClear = true;
            rebuildWidgets();
            return;
        }
        confirmClear = false;
        queue().clear();
        show("Queue cleared.", GREY);
        rebuildWidgets();
    }

    private void addSelected() {
        MacroProgram sel = Services.selected;
        if (sel == null) {
            show("No recording is selected. Click \"From list…\" instead, or select one in My recordings.", RED);
            return;
        }
        queue().add(sel);
        show("Added \"" + sel.name() + "\" (with its current placement).", GREEN);
        rebuildWidgets();
    }

    void added(MacroProgram p) {
        show("Added \"" + p.name() + "\".", GREEN);
    }

    private void start() {
        Executor ex = Services.executor;
        if (ex == null) {
            show("Can't start: the building part of the mod did not load. Restart the game.", RED);
            return;
        }
        if (ex.isRunning()) {
            show("Something is already running; the queue continues after it.", GREY);
            return;
        }
        MacroProgram next = queue().poll();
        if (next == null) {
            show("The queue is empty.", RED);
            return;
        }
        onClose();
        ex.start(minecraft, next);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int cx = width / 2;
        int from = page * perPage();
        for (int r = 0; r < rowY.size(); r++) {
            Ui.row(g, rowLeft(), rowY.get(r) - 2, rowLeft() + rowW(), rowY.get(r) + 22, from + r, from + r == 0);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⇅", "Task queue", "A to-do list: recordings run one after another, top first.");
        FileTaskQueue q = queue();
        if (q == null) {
            Ui.message(g, font, "The queue could not load. Restart the game; if it stays, send Claude the log.",
                    RED, cx, Ui.HEADER + 20, width - 20);
            return;
        }
        MacroProgram cur = q.current();
        Executor ex = Services.executor;
        boolean running = ex != null && ex.isRunning();
        String now;
        int nowColor;
        if (cur != null && running) {
            now = (ex.isPaused() ? "⏸ Paused: " : "▶ Now running: ") + shorten(Ui.friendlyName(cur.name()), 28) + " ×" + cur.repetitions()
                    + "  " + Math.round(ex.progress() * 100) + "%";
            nowColor = ex.isPaused() ? Ui.GOLD : GREEN;
        } else if (cur != null) {
            String why = ex == null ? "" : ex.lastStopReason();
            now = "Last: " + shorten(Ui.friendlyName(cur.name()), 28) + (why == null || why.isEmpty() ? " ✔ finished" : " ■ stopped: "
                    + shorten(why, 40));
            nowColor = why == null || why.isEmpty() ? GREY : RED;
        } else {
            now = running ? "▶ Something not from the queue is running" : "Nothing is running right now.";
            nowColor = GREY;
        }
        g.centeredText(font, Ui.fit(font, now, width - 16), cx, Ui.HEADER + 4, nowColor);
        String timer = ScheduleInit.badgeText();
        if (timer != null) g.centeredText(font, "⏰ " + timer, cx, Ui.HEADER + 16, Ui.AQUA);
        List<MacroProgram> items = q.list();
        if (items.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 30, "⇅", "The queue is empty",
                    "Add recordings with ✚ below. They run top first.");
        }
        int from = page * perPage();
        for (int r = 0; r < rowY.size(); r++) {
            int idx = from + r;
            if (idx >= items.size()) break;
            MacroProgram p = items.get(idx);
            int y = rowY.get(r);
            g.text(font, Ui.fit(font, (idx + 1) + ". " + Ui.friendlyName(p.name()), nameW), rowLeft() + 6, y + 6,
                    idx == 0 ? WHITE : GREY);
            g.centeredText(font, "×" + p.repetitions(), repsX, y + 6, Ui.GOLD);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
