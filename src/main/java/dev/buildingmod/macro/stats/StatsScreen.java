package dev.buildingmod.macro.stats;

import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * X6 "≡ Build stats": past builds on the left (newest first, ▶ = building now), the numbers of the
 * chosen one on the right, totals of all builds on top. Works with a null parent.
 */
public class StatsScreen extends Screen {
    private static final int ROW = 22;
    private final Screen parent;
    private final List<BuildStats> builds = new ArrayList<>();
    private final List<Integer> rowY = new ArrayList<>();
    private BuildStats chosen;
    private int page;
    private String confirm = "";
    private String message = "";
    private int messageColor = Ui.GREY;

    public StatsScreen(Screen parent) {
        super(Component.literal("Build stats"));
        this.parent = parent;
    }

    private static StatsStore store() {
        return StatsInit.store();
    }

    private int listX1() {
        return 6;
    }

    private int listX2() {
        return Math.min(190, width / 2 - 10);
    }

    private int listTop() {
        return Ui.HEADER + 20;
    }

    private int listBottom() {
        return height - Ui.FOOTER - 22;
    }

    private int perPage() {
        return Math.max(1, (listBottom() - listTop()) / ROW);
    }

    private int pages() {
        return Math.max(1, (builds.size() + perPage() - 1) / perPage());
    }

    @Override
    protected void init() {
        builds.clear();
        rowY.clear();
        if (store() != null) builds.addAll(store().all());
        if (chosen == null || !builds.contains(chosen)) chosen = builds.isEmpty() ? null : builds.get(0);
        page = Math.min(page, pages() - 1);

        int from = page * perPage();
        int y = listTop();
        for (int i = from; i < Math.min(builds.size(), from + perPage()); i++) {
            BuildStats s = builds.get(i);
            rowY.add(y);
            addRenderableWidget(Ui.button("›", listX2() - 22, y + 1, 20,
                    "Show the numbers of this build on the right.", b -> {
                        chosen = s;
                        confirm = "";
                        rebuildWidgets();
                    }));
            y += ROW;
        }
        if (pages() > 1) {
            int py = listBottom() + 1;
            addRenderableWidget(Ui.button("<", listX1(), py, 20, "Newer builds", b -> {
                page = (page + pages() - 1) % pages();
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", listX2() - 20, py, 20, "Older builds", b -> {
                page = (page + 1) % pages();
                rebuildWidgets();
            }));
        }

        int cx = width / 2;
        int by = Ui.footerY(height);
        boolean sureOne = "one".equals(confirm);
        Ui.Cols fc = Ui.cols(width, 3, 104);
        var del = Ui.button(sureOne ? "Sure?" : "✖ Delete", fc.x(0), by, fc.w(),
                sureOne ? "Click again to delete the numbers of this build." : "Forget the build chosen on the right. You will be asked to click twice.",
                b -> deleteChosen());
        del.active = chosen != null && !chosen.isRunning();
        addRenderableWidget(del);
        boolean sureAll = "all".equals(confirm);
        var clear = Ui.button(sureAll ? "Sure? All?" : "✖ Delete all", fc.x(1), by, fc.w(),
                sureAll ? "Click again to delete the numbers of every build. This cannot be undone."
                        : "Forget every build in the list. You will be asked to click twice.",
                b -> clearAll());
        clear.active = !builds.isEmpty();
        addRenderableWidget(clear);
        addRenderableWidget(Ui.button("✔ Done", fc.x(2), by, fc.w(), "Go back.", b -> onClose()));
    }

    private void deleteChosen() {
        if (chosen == null || store() == null) return;
        if (!"one".equals(confirm)) {
            confirm = "one";
            rebuildWidgets();
            return;
        }
        confirm = "";
        store().remove(chosen);
        message = "Deleted the numbers of \"" + chosen.name + "\".";
        messageColor = Ui.GREY;
        chosen = null;
        saveQuietly();
        rebuildWidgets();
    }

    private void clearAll() {
        if (store() == null) return;
        if (!"all".equals(confirm)) {
            confirm = "all";
            rebuildWidgets();
            return;
        }
        confirm = "";
        BuildStats live = StatsInit.recorder() == null ? null : StatsInit.recorder().current();
        store().clear();
        if (live != null) store().upsert(live); // the build running now keeps counting
        chosen = null;
        message = "All build stats deleted.";
        messageColor = Ui.GREY;
        saveQuietly();
        rebuildWidgets();
    }

    private void saveQuietly() {
        try {
            store().save();
        } catch (Exception e) {
            message = "Could not save: " + e.getMessage();
            messageColor = Ui.RED;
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
        if (builds.isEmpty()) return;
        Ui.panel(g, listX2() + 6, listTop() - 2, width - 6, listBottom());
        int from = page * perPage();
        for (int i = 0; i < rowY.size(); i++) {
            BuildStats s = builds.get(from + i);
            Ui.row(g, listX1(), rowY.get(i), listX2(), rowY.get(i) + ROW - 1, i, s == chosen);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        Ui.title(g, font, width, "≡", "Build stats", "Blocks, time and money of each build. Newest first.");
        int cx = width / 2;
        if (store() == null) {
            Ui.message(g, font, "Build stats could not load. Restart the game; if it stays, send Claude the log.",
                    Ui.RED, cx, Ui.HEADER + 40, width - 20);
            return;
        }
        if (builds.isEmpty()) {
            g.centeredText(font, "No builds yet.", cx, Ui.HEADER + 30, Ui.WHITE);
            g.centeredText(font, "Pick a recording and press " + Ui.key("key.macrorecorder.play")
                    + ". When it ends, its numbers show up here.", cx, Ui.HEADER + 44, Ui.GREY);
            Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 14, width - 20);
            return;
        }

        StatsFormat.Totals t = StatsFormat.totals(builds);
        String totals = "All " + t.builds() + (t.builds() == 1 ? " build: " : " builds: ")
                + StatsFormat.number(t.placed()) + " blocks · " + StatsFormat.duration(t.activeMs())
                + (t.money() >= 0.005 ? " · spent " + StatsFormat.money(t.money()) : "");
        g.centeredText(font, Ui.fit(font, totals, width - 12), cx, Ui.HEADER + 6, Ui.AQUA);

        int from = page * perPage();
        int nameW = listX2() - listX1() - 40;
        for (int i = 0; i < rowY.size(); i++) {
            BuildStats s = builds.get(from + i);
            int y = rowY.get(i);
            g.text(font, icon(s), listX1() + 4, y + 7, color(s));
            g.text(font, Ui.fit(font, Ui.friendlyName(s.name), nameW), listX1() + 16, y + 3, s == chosen ? Ui.GREEN : Ui.WHITE);
            g.text(font, Ui.fit(font, StatsFormat.when(s.startedAt, ZoneId.systemDefault()) + "  " + StatsFormat.number(s.placed) + " blocks",
                    nameW), listX1() + 16, y + 12, Ui.DIM);
        }
        Ui.pageLabel(g, font, page, pages(), (listX1() + listX2()) / 2, listBottom() + 7);

        if (chosen != null) details(g, chosen, listX2() + 12, listTop() + 4, width - 12);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 14, width - 20);
    }

    private void details(GuiGraphicsExtractor g, BuildStats s, int x, int y, int x2) {
        int w = x2 - x;
        g.text(font, Ui.fit(font, Ui.friendlyName(s.name), w), x, y, Ui.GOLD);
        y += 11;
        g.text(font, Ui.fit(font, icon(s) + " " + StatsFormat.result(s), w), x, y, color(s));
        y += 13;
        y = line(g, x, y, w, "Blocks placed", StatsFormat.number(s.placed), Ui.WHITE);
        if (s.broken > 0) {
            String br = StatsFormat.number(s.broken) + (s.cleared > 0 ? " (" + StatsFormat.number(s.cleared) + " to clear the area)" : "");
            y = line(g, x, y, w, "Blocks broken", br, Ui.WHITE);
        }
        String time = StatsFormat.duration(s.activeMs) + (s.pausedMs >= 1000 ? " (+ " + StatsFormat.duration(s.pausedMs) + " paused)" : "");
        y = line(g, x, y, w, "Time building", time, Ui.WHITE);
        y = line(g, x, y, w, "Speed", s.blocksPerMinute() > 0 ? StatsFormat.rate(s) + " blocks a minute" : "–", Ui.WHITE);
        y = line(g, x, y, w, "Money on /shop", s.moneySpent >= 0.005 ? StatsFormat.money(s.moneySpent) : "nothing", Ui.WHITE);
        String check = StatsFormat.check(s);
        if (!check.isEmpty()) y = line(g, x, y, w, "Build check", check, s.stillWrong > 0 ? Ui.RED : Ui.GREEN);
        if (s.resumes > 0) y = line(g, x, y, w, "Continued", s.resumes + (s.resumes == 1 ? " time" : " times") + " after a stop or crash", Ui.WHITE);

        // the three blocks placed most
        List<Map.Entry<String, Integer>> top = new ArrayList<>(s.placedById.entrySet());
        top.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        if (!top.isEmpty() && y + 20 < listBottom()) {
            y += 3;
            g.text(font, "Most used:", x, y + 4, Ui.GREY);
            int ix = x + font.width("Most used:") + 6;
            for (int i = 0; i < Math.min(3, top.size()); i++) {
                Map.Entry<String, Integer> e = top.get(i);
                String n = "×" + StatsFormat.number(e.getValue());
                if (ix + 18 + font.width(n) > x2) break;
                Ui.itemIcon(g, e.getKey(), ix, y);
                g.text(font, n, ix + 18, y + 4, Ui.WHITE);
                ix += 18 + font.width(n) + 8;
            }
        }
    }

    private int line(GuiGraphicsExtractor g, int x, int y, int w, String label, String value, int color) {
        if (w >= 200) {
            g.text(font, label + ":", x, y, Ui.GREY);
            int vx = x + Math.min(92, w / 2);
            g.text(font, Ui.fit(font, value, w - (vx - x)), vx, y, color);
        } else {
            // narrow panel: the value sits on the right, the label gets what is left
            String v = Ui.fit(font, value, w * 55 / 100);
            int vw = font.width(v);
            g.text(font, v, x + w - vw, y, color);
            g.text(font, Ui.fit(font, label, w - vw - 6), x, y, Ui.GREY);
        }
        return y + 11;
    }

    private static String icon(BuildStats s) {
        return switch (s.result) {
            case RUNNING -> "▶";
            case FINISHED -> "✔";
            case STOPPED -> "■";
            case INTERRUPTED -> "⚠";
        };
    }

    private static int color(BuildStats s) {
        return switch (s.result) {
            case RUNNING, FINISHED -> Ui.GREEN;
            case STOPPED -> Ui.GOLD;
            case INTERRUPTED -> Ui.RED;
        };
    }
}
