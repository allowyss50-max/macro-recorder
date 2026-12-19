package dev.buildingmod.macro.coop.panel;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.coop.net.CoopNet;
import dev.buildingmod.macro.coop.net.CoopNode;
import dev.buildingmod.macro.ui.SettingsScreen;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * X7 "☻ Team": every co-op game window on the left (♛ = leader, you are marked), and for the chosen
 * one on the right: what it is doing, its progress, health, food, where it is and what it carries.
 * Refreshes by itself every second. Works with a null parent and with co-op off (then it shows you).
 */
public class TeamScreen extends Screen {
    private static final int ROW = 24;
    private final Screen parent;
    private String chosen;
    private int page;
    /** Rebuild the buttons when the member list changes. */
    private List<String> shownNames = List.of();

    private record Member(String name, TeamStatus status, long receivedAt, boolean you, boolean leader) {}

    public TeamScreen(Screen parent) {
        super(Component.literal("Team"));
        this.parent = parent;
    }

    private static TeamPanel panel() {
        return TeamPanelInit.panel();
    }

    private List<Member> members() {
        List<Member> out = new ArrayList<>();
        TeamPanel p = panel();
        if (p == null) return out;
        CoopNode node = CoopNet.node();
        String leader = node == null || !node.isActive() ? null : node.leaderName();
        long now = System.currentTimeMillis();
        TeamStatus me = p.self();
        List<TeamPanel.Received> others = p.others();
        List<String> order = node == null || !node.isActive() ? List.of() : node.members();
        String selfName = node != null ? node.selfName() : me != null ? me.player() : "";
        boolean meAdded = false;
        for (String n : order) {
            if (n.equals(selfName)) {
                if (me != null) out.add(new Member(n, me, now, true, n.equals(leader)));
                meAdded = true;
                continue;
            }
            for (TeamPanel.Received r : others) {
                if (r.status().player().equals(n)) out.add(new Member(n, r.status(), r.receivedAt(), false, n.equals(leader)));
            }
        }
        if (!meAdded && me != null) out.add(0, new Member(me.player(), me, now, true, false));
        return out;
    }

    private int listX2() {
        return Math.min(178, width / 2 - 20);
    }

    private int listTop() {
        return Ui.HEADER + 6;
    }

    private int listBottom() {
        return height - Ui.FOOTER - 22;
    }

    private int perPage() {
        return Math.max(1, (listBottom() - listTop()) / ROW);
    }

    @Override
    protected void init() {
        List<Member> ms = members();
        shownNames = ms.stream().map(Member::name).toList();
        int pages = Math.max(1, (ms.size() + perPage() - 1) / perPage());
        page = Math.min(page, pages - 1);
        if (chosen == null || !shownNames.contains(chosen)) chosen = ms.isEmpty() ? null : ms.get(0).name();

        int from = page * perPage();
        int y = listTop();
        for (int i = from; i < Math.min(ms.size(), from + perPage()); i++) {
            String n = ms.get(i).name();
            addRenderableWidget(Ui.button("›", listX2() - 22, y + 2, 20, "Show everything about " + n + " on the right.", b -> {
                chosen = n;
            }));
            y += ROW;
        }
        if (pages > 1) {
            int pc = pages;
            addRenderableWidget(Ui.button("<", 6, listBottom() + 1, 20, "Previous page", b -> {
                page = (page + pc - 1) % pc;
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", listX2() - 20, listBottom() + 1, 20, "Next page", b -> {
                page = (page + 1) % pc;
                rebuildWidgets();
            }));
        }

        int cx = width / 2;
        int by = Ui.footerY(height);
        addRenderableWidget(Ui.button("⚙ Co-op settings", cx - 155, by, 150,
                "Turn co-op on or off and change its settings (Online tab).",
                b -> minecraft.gui.setScreen(SettingsScreen.atTab(this, 5))));
        addRenderableWidget(Ui.button("✔ Done", cx + 5, by, 150, "Go back.", b -> onClose()));
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        List<Member> ms = members();
        if (!ms.stream().map(Member::name).toList().equals(shownNames)) {
            rebuildWidgets(); // someone joined or left: new rows
            ms = members();
        }
        int from = page * perPage();
        int x1 = 6, x2 = listX2();
        // rows behind the buttons
        for (int i = from, r = 0; i < Math.min(ms.size(), from + perPage()); i++, r++) {
            int y = listTop() + r * ROW;
            Ui.row(g, x1, y, x2, y + ROW - 1, r, ms.get(i).name().equals(chosen));
        }
        if (!ms.isEmpty()) Ui.panel(g, x2 + 6, listTop(), width - 6, listBottom());
        super.extractRenderState(g, mouseX, mouseY, partialTick);

        int cx = width / 2;
        Ui.title(g, font, width, "☻", "Team", "What each of your game windows is doing now.");
        if (panel() == null) {
            Ui.message(g, font, "The team panel could not load. Restart the game; if it stays, send Claude the log.",
                    Ui.RED, cx, Ui.HEADER + 40, width - 20);
            return;
        }
        if (ms.isEmpty()) {
            g.centeredText(font, "Join a world or server to see your team.", cx, Ui.HEADER + 30, Ui.GREY);
            return;
        }

        long now = System.currentTimeMillis();
        for (int i = from, r = 0; i < Math.min(ms.size(), from + perPage()); i++, r++) {
            Member m = ms.get(i);
            int y = listTop() + r * ROW;
            boolean stale = !m.you() && TeamStatus.isStale(m.receivedAt(), now, TeamPanel.STALE_MS);
            int c = stale ? Ui.DIM : color(m.status().state());
            g.text(font, icon(m.status().state()), x1 + 4, y + 8, c);
            String name = (m.leader() ? "♛ " : "") + m.name() + (m.you() ? " (you)" : "");
            int w = x2 - x1 - 42;
            g.text(font, Ui.fit(font, name, w), x1 + 16, y + 3, m.leader() ? Ui.GOLD : Ui.WHITE);
            g.text(font, Ui.fit(font, stale ? "no news for " + (now - m.receivedAt()) / 1000 + " s" : m.status().activity(), w),
                    x1 + 16, y + 13, stale ? Ui.DIM : Ui.GREY);
        }
        int pages = Math.max(1, (ms.size() + perPage() - 1) / perPage());
        Ui.pageLabel(g, font, page, pages, (x1 + x2) / 2, listBottom() + 7);

        Member sel = null;
        for (Member m : ms) if (m.name().equals(chosen)) sel = m;
        if (sel != null) details(g, sel, ms, x2 + 12, listTop() + 6, width - 12, now);

        // a hint under the list when nobody else is here
        String hint = hint(ms.size());
        if (hint != null) Ui.message(g, font, hint, hint.startsWith("⚠") ? Ui.RED : Ui.GREY, cx, height - Ui.FOOTER - 12, width - 20);
    }

    private String hint(int count) {
        if (!Settings.coopEnabled) return "ℹ Co-op is off, so only you are shown. Turn it on in Co-op settings.";
        String err = CoopNet.lastError();
        if (err != null) return "⚠ Co-op could not start: " + err;
        CoopNode node = CoopNet.node();
        if (node == null || !node.isActive()) return "ℹ Co-op is starting. Join the same server in every window.";
        List<String> silent = panel().silentMembers();
        if (!silent.isEmpty()) return "ℹ Waiting for news from " + String.join(", ", silent) + "…";
        if (count <= 1) return "ℹ No other windows yet. Open more game windows with co-op on, on the same server.";
        return null;
    }

    private void details(GuiGraphicsExtractor g, Member m, List<Member> all, int x, int y, int x2, long now) {
        TeamStatus s = m.status();
        int w = x2 - x;
        String head = (m.leader() ? "♛ " : "") + m.name() + (m.you() ? " (you)" : "") + (m.leader() ? " – leader" : "");
        g.text(font, Ui.fit(font, head, w), x, y, Ui.GOLD);
        y += 12;
        g.text(font, Ui.fit(font, icon(s.state()) + " " + s.activity(), w), x, y, color(s.state()));
        y += 11;
        if (s.progress() >= 0) {
            int bw = w - 34;
            g.fill(x, y + 2, x + bw, y + 6, 0x60FFFFFF);
            g.fill(x, y + 2, x + (int) Math.round(bw * Math.min(1, s.progress())), y + 6, Ui.GREEN);
            g.text(font, Math.round(s.progress() * 100) + "%", x + bw + 4, y, Ui.WHITE);
            y += 11;
        }
        if (s.state() == TeamStatus.State.OFFLINE) return;
        if (s.placed() > 0) {
            g.text(font, "Blocks placed this build: " + s.placed(), x, y, Ui.GREY);
            y += 11;
        }
        // health and food
        int hp = Math.round(s.health());
        g.text(font, "❤ " + hp + " / " + Math.round(s.maxHealth()), x, y, hp <= 6 ? Ui.RED : 0xFFFF8080);
        g.text(font, "Food " + s.food() + " / 20", x + 70, y, s.food() <= 6 ? Ui.RED : Ui.GOLD);
        y += 11;
        // where
        String where = s.x() + " " + s.y() + " " + s.z() + "  " + dimensionName(s.dimension());
        Member me = null;
        for (Member a : all) if (a.you()) me = a;
        if (me != null && !m.you()) {
            int d = s.distanceTo(me.status().x(), me.status().y(), me.status().z(), me.status().dimension());
            where += d < 0 ? "  (other world)" : "  (" + d + " blocks away)";
        }
        g.text(font, Ui.fit(font, where, w), x, y, Ui.GREY);
        y += 13;
        // holding
        if (!s.held().isEmpty()) {
            g.text(font, "Holding:", x, y + 4, Ui.GREY);
            int hx = x + font.width("Holding:") + 4;
            Ui.itemIcon(g, s.held(), hx, y);
            g.text(font, Ui.fit(font, Ui.itemName(s.held()), x2 - hx - 20), hx + 18, y + 4, Ui.WHITE);
            y += 18;
        }
        // inventory
        g.text(font, "Carries (" + s.freeSlots() + " free slots):", x, y, Ui.GREY);
        y += 11;
        if (s.items().isEmpty()) {
            g.text(font, "nothing", x, y + 4, Ui.DIM);
            return;
        }
        int cell = 38;
        int perRow = Math.max(1, w / cell);
        int i = 0;
        for (Map.Entry<String, Integer> e : s.items().entrySet()) {
            int cxp = x + (i % perRow) * cell;
            int cyp = y + (i / perRow) * 18;
            if (cyp + 16 > listBottom()) break;
            Ui.itemIcon(g, e.getKey(), cxp, cyp);
            g.text(font, String.valueOf(e.getValue()), cxp + 17, cyp + 5, Ui.WHITE);
            i++;
        }
    }

    private static String icon(TeamStatus.State s) {
        return switch (s) {
            case BUILDING, PLAYING -> "▶";
            case PAUSED -> "⏸";
            case RECORDING -> "●";
            case STOPPED -> "■";
            case OFFLINE -> "✖";
            case IDLE -> "○";
        };
    }

    private static int color(TeamStatus.State s) {
        return switch (s) {
            case BUILDING, PLAYING -> Ui.GREEN;
            case PAUSED -> Ui.GOLD;
            case RECORDING, STOPPED -> Ui.RED;
            case OFFLINE -> Ui.DIM;
            case IDLE -> Ui.AQUA;
        };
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
