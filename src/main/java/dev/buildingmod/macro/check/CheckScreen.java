package dev.buildingmod.macro.check;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v4.BuildChecker;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * "✔ Check my build": compares the selected build with the world right now (also when it was built by
 * hand or long ago), lists the wrong or missing blocks and can fix them.
 */
public class CheckScreen extends Screen {
    private static final int LINE = 14;

    private final Screen parent;
    private final List<CheckLogic.Wrong> wrong = new ArrayList<>();
    private BuildChecker.Result result;
    private MacroProgram checkedProgram;
    private String message = "";
    private int messageColor = Ui.GREY;
    private int page;

    public CheckScreen(Screen parent) {
        super(Component.literal("Check my build"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 100) / LINE);
    }

    private int pages() {
        return Math.max(1, (wrong.size() + perPage() - 1) / perPage());
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int by = Ui.footerY(height);
        page = Math.min(page, pages() - 1);
        if (pages() > 1) {
            addRenderableWidget(Ui.button("<", left(), by - 26, 20, "Previous page", b -> {
                page = (page + pages() - 1) % pages();
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button(">", left() + contentW() - 20, by - 26, 20, "Next page", b -> {
                page = (page + 1) % pages();
                rebuildWidgets();
            }));
        }
        Ui.Cols fc = Ui.cols(width, 3, 124);
        addRenderableWidget(Ui.button("✔ Check now", fc.x(0), by, fc.w(),
                "Look at every block of the selected build and find the ones that are wrong or missing.", b -> check()));
        addRenderableWidget(Ui.button("⚒ Fix them", fc.x(1), by, fc.w(),
                "Walk there and fix every wrong or missing block on the list (you need the blocks with you or in your chests).",
                b -> fix()));
        addRenderableWidget(Ui.button("Back", fc.x(2), by, fc.w(), "Close this screen.", b -> onClose()));
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private void check() {
        MacroProgram p = Services.selected;
        wrong.clear();
        result = null;
        page = 0;
        if (minecraft == null || minecraft.level == null) {
            show("Join a world first.", Ui.RED);
            rebuildWidgets();
            return;
        }
        BuildRun run = p == null ? null : BuildRun.of(p);
        if (run == null || !run.isBuild()) {
            show(p == null ? "Nothing is selected. Load a schematic (K) or pick a recording in My recordings first."
                    : "\"" + p.name() + "\" does not place any blocks, so there is nothing to check.", Ui.RED);
            rebuildWidgets();
            return;
        }
        BuildChecker checker = V4Services.checker;
        if (checker == null) {
            show("The checker did not load. Restart the game.", Ui.RED);
            return;
        }
        result = checker.check(minecraft, run);
        checkedProgram = p;
        CheckLogic.Outcome o = BuildCheckerImpl.lastOutcome;
        if (o != null) wrong.addAll(o.wrong());
        String far = result.notLoaded() > 0 ? " " + result.notLoaded() + " blocks are too far away to see: walk closer and check again." : "";
        if (result.wrong() == 0) {
            show("All " + result.checked() + " blocks are right!" + far, Ui.GREEN);
        } else {
            show(result.wrong() + " of " + result.checked() + " blocks are wrong or missing. Click \"Fix them\" to fix them." + far, Ui.GOLD);
        }
        rebuildWidgets();
    }

    private void fix() {
        if (result == null || checkedProgram != Services.selected) {
            show("Click \"Check now\" first.", Ui.RED);
            return;
        }
        if (result.fix() == null) {
            show("Nothing to fix: every block is right.", Ui.GREEN);
            return;
        }
        if (Services.executor == null || minecraft == null || minecraft.player == null) {
            show("Join a world first.", Ui.RED);
            return;
        }
        if (Services.executor.isRunning()) {
            show("Something is already running. Stop it first (" + Ui.key("key.macrorecorder.stop") + ").", Ui.RED);
            return;
        }
        Services.executor.start(minecraft, result.fix());
        minecraft.gui.setScreen(null);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private int contentW() {
        return Ui.contentW(width, 400);
    }

    private int left() {
        return Ui.left(width, contentW());
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        if (!wrong.isEmpty()) {
            Ui.panel(g, left(), Ui.HEADER + 36, left() + contentW(), Ui.HEADER + 44 + perPage() * LINE);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "✔", "Check my build", "Find wrong or missing blocks, and fix them.");
        MacroProgram p = Services.selected;
        String sel = p == null ? "Selected: nothing" : "Selected: " + Ui.fit(font, Ui.friendlyName(p.name()), width - 80);
        g.centeredText(font, sel, cx, Ui.HEADER + 10, p == null ? Ui.GREY : Ui.WHITE);
        if (result == null) {
            g.centeredText(font, "Stand near your build and click \"Check now\".", cx, Ui.HEADER + 24, Ui.GREY);
        } else if (!wrong.isEmpty()) {
            int L = left() + 6, W = contentW() - 12;
            int shouldX = L + W * 30 / 100, nowX = L + W * 66 / 100;
            g.text(font, "Where", L, Ui.HEADER + 24, Ui.GOLD);
            g.text(font, "Should be", shouldX, Ui.HEADER + 24, Ui.GOLD);
            g.text(font, "Is now", nowX, Ui.HEADER + 24, Ui.GOLD);
            int y = Ui.HEADER + 40;
            int from = page * perPage();
            for (int i = from; i < Math.min(wrong.size(), from + perPage()); i++) {
                CheckLogic.Wrong w = wrong.get(i);
                String now = w.turned() ? "turned wrong" : CheckLogic.nice(w.found()).equals("air") ? "missing" : CheckLogic.nice(w.found());
                g.text(font, Ui.fit(font, CheckLogic.pos(w.key()), shouldX - L - 4), L, y, Ui.GREY);
                g.text(font, Ui.fit(font, CheckLogic.nice(w.wanted()), nowX - shouldX - 4), shouldX, y, Ui.WHITE);
                g.text(font, Ui.fit(font, now, L + W - nowX), nowX, y, Ui.RED);
                y += LINE;
            }
            Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        }
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
