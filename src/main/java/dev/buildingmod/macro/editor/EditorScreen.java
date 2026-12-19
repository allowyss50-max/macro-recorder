package dev.buildingmod.macro.editor;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The recording editor. Left: the actions of one segment (click = select, shift-click = select a
 * range). Right: one-click tools. Bottom: a command box that accepts everything (type "help").
 * Every change is one undo step, goes live in Services.selected and is saved to the library.
 */
public class EditorScreen extends Screen {
    private static final int WHITE = Ui.WHITE, GREY = Ui.GREY, GREEN = Ui.GREEN, RED = Ui.RED, GOLD = Ui.GOLD;
    private static final int TOP = Ui.HEADER + 4;
    private static final int ROW_H = 14;

    private final Screen parent;
    private EditBox box;
    private String boxText = "";
    private String message = "Click a step, then a button on the right. Shift-click picks many.";
    private int messageColor = GREY;
    private int top;
    /** Page of the tool buttons when they don't all fit (small windows). */
    private int toolPage;

    public EditorScreen(Screen parent) {
        super(Component.literal("Recording editor"));
        this.parent = parent;
    }

    private EditorSession s() {
        return EditorState.session;
    }

    private int rows() {
        return Math.max(4, (height - TOP - 24 - 52 - (lines().length - 1) * 10) / ROW_H);
    }

    /** Width of one tool button (two columns of them on the right). */
    private int toolW() {
        return Ui.narrow(width) ? 64 : 86;
    }

    /** x of the tool columns. */
    private int toolX() {
        return width - 8 - (2 * toolW() + 4);
    }

    private int listWidth() {
        return toolX() - 8 - 8;
    }

    @Override
    protected void init() {
        EditorSession s = EditorState.current();
        int bottom = height - 26;
        box = new EditBox(font, 8, bottom, width - 90, 20, Component.literal("Command"));
        box.setMaxLength(256);
        box.setValue(boxText);
        box.setHint(Component.literal("command, e.g. help"));
        box.setResponder(v -> boxText = v);
        addRenderableWidget(Ui.tip(box, "For experts: type a command here and press Run. Type help to see all commands."));
        addRenderableWidget(btn("▶ Run", width - 78, bottom, 70, "Do the command typed on the left.", () -> run(boxText, true)));
        if (s == null) {
            addRenderableWidget(btn("✔ Done", width / 2 - 40, height / 2 + 10, 80, "Go back.", this::onClose));
            return;
        }
        if (mc().player != null) EditorState.commands.setCamera(mc().player.getYRot(), mc().player.getXRot());

        // segment bar
        addRenderableWidget(btn("<", 8, TOP, 20, "Previous part. A recording is split into parts at every teleport.", () -> run("prevseg", false)));
        addRenderableWidget(btn(">", 30, TOP, 20, "Next part. A recording is split into parts at every teleport.", () -> run("nextseg", false)));

        // action list
        List<MacroAction> actions = s.actions();
        if (s.hasSelection() && (s.selFrom() < top || s.selFrom() >= top + rows())) top = Math.max(0, s.selFrom() - rows() / 2);
        top = Math.max(0, Math.min(top, Math.max(0, actions.size() - rows())));
        int y = TOP + 24;
        for (int i = top; i < Math.min(actions.size(), top + rows()); i++) {
            int idx = i;
            String text = (s.isSelected(i) ? "» " : "   ") + (i + 1) + ". " + ActionText.describe(actions.get(i));
            addRenderableWidget(Button.builder(Component.literal(Ui.fit(font, text, listWidth() - 36)), b -> {
                boolean shift = InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
                s.click(idx, shift);
                message = "Selected " + (s.selFrom() == s.selTo() ? "action " + (s.selFrom() + 1) : "actions " + (s.selFrom() + 1) + "-" + (s.selTo() + 1));
                messageColor = GREY;
                rebuildWidgets();
            }).bounds(8, y, listWidth() - 30, ROW_H)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "Click to pick this step. Shift-click to pick all steps up to here.")))
                    .build());
            y += ROW_H;
        }
        int lx = 8 + listWidth() - 26;
        addRenderableWidget(btn("▲", lx, TOP + 24, 20, "Scroll up", () -> { top = Math.max(0, top - rows() + 1); rebuildWidgets(); }));
        addRenderableWidget(btn("▼", lx, TOP + 46, 20, "Scroll down", () -> { top = top + rows() - 1; rebuildWidgets(); }));

        // tools
        int tx = toolX(), tw = toolW(), ty = TOP;
        String[][] tools = {
                {"✎ Change…", "@edit", "Change the selected step: its text goes into the box below, edit it and press Run."},
                {"✖ Delete", "del", "Delete the selected steps."},
                {"▲ Move up", "up", "Move the selected steps one place earlier."},
                {"▼ Move down", "down", "Move the selected steps one place later."},
                {"Undo", "undo", "Take back the last change."},
                {"Redo", "redo", "Do the change again that you took back."},
                {"Copy", "dup", "Copy the selected steps right after themselves."},
                {"⌛ Wait 1 s", "wait 20", "Add a 1 second pause after the selected step."},
                {"Repeat…", "@repeat 5 0 1 0", "Repeat the selection several times, each copy moved a bit (e.g. 5 times, 1 block up)."},
                {"Shift…", "@shift 1 0 0", "Move the selected steps by some blocks (x y z)."},
                {"Mirror X", "mirror x", "Flip the selection left-right (east-west)."},
                {"Mirror Z", "mirror z", "Flip the selection front-back (north-south)."},
                {"Turn 90°", "rotate 90", "Turn the selection a quarter turn."},
                {"Replace…", "@replace cobblestone stone", "Swap one block for another, e.g. cobblestone for stone."},
                {"Split here", "split", "Cut this part in two at the selected step."},
                {"Join next", "merge", "Join this part with the next one."},
                {"Copy part", "segdup", "Make a copy of this whole part."},
                {"Delete part", "segdel", "Delete this whole part."},
                {"Tear-down", "teardown", "Make a recording that breaks everything this one builds."},
                {"Clean up", "cleanup", "Remove useless steps, like placing and then breaking the same block."},
                {"Materials", "materials", "Count which blocks this recording needs."},
                {EditorState.highlight ? "Highlight: ON" : "Highlight: OFF", "@highlight",
                        "The selected steps glow in the world (green = place, red = break). Click to turn it on or off."},
                {"❓ Help", "help", "List every command you can type in the box."},
                {"✔ Done", "@done", "Save and close the editor. Changes are saved automatically."},
        };
        int slots = Math.max(4, ((height - 60 - ty) / 22 + 1) * 2);
        boolean paged = tools.length > slots;
        int perPage = paged ? slots - 1 : slots;
        int pages = (tools.length + perPage - 1) / perPage;
        toolPage = Math.floorMod(toolPage, pages);
        int from = toolPage * perPage;
        int n = Math.min(perPage, tools.length - from);
        for (int k = 0; k < n; k++) {
            int i = from + k;
            String label = tools[i][0], c = tools[i][1];
            int bx = tx + (k % 2) * (tw + 4), by = ty + (k / 2) * 22;
            addRenderableWidget(btn(label, bx, by, tw, tools[i][2], () -> tool(c)));
        }
        if (paged) {
            int k = perPage;
            addRenderableWidget(btn("More ▶ " + (toolPage + 1) + "/" + pages, tx + (k % 2) * (tw + 4), ty + (k / 2) * 22, tw,
                    "Show more tools. The window is too small to show them all at once.", () -> {
                        toolPage++;
                        rebuildWidgets();
                    }));
        }
    }

    private void tool(String c) {
        switch (c) {
            case "@done" -> onClose();
            case "@highlight" -> {
                EditorState.highlight = !EditorState.highlight;
                EditorSession hs = s();
                show(EditorState.highlight
                        ? "Highlight on: the selected steps glow in the world" + (hs != null && hs.hasSelection() ? "." : ". Click a step first.")
                        : "Highlight off.", GREY);
                rebuildWidgets();
            }
            case "@edit" -> {
                EditorSession s = s();
                if (s == null || !s.hasSelection()) {
                    show("Click a step in the list first.", RED);
                    return;
                }
                String f = ActionText.format(s.actions().get(s.selFrom()));
                if (f == null) {
                    show("This step is recorded key presses, which can't be changed as text. You can cut it shorter: trim START END", GOLD);
                    boxText = "trim 0 0";
                } else {
                    boxText = "set " + f;
                    show("Change the text in the box below, then press Run.", GREY);
                }
                rebuildWidgets();
            }
            default -> {
                if (c.startsWith("@")) {
                    boxText = c.substring(1);
                    show("Change the numbers in the box below, then press Run.", GREY);
                    rebuildWidgets();
                } else {
                    run(c, false);
                }
            }
        }
    }

    private void run(String line, boolean fromBox) {
        if (EditorState.current() == null) {
            show("No recording is selected. Open My recordings and click Edit next to one.", RED);
            return;
        }
        EditorCommands.Result r = EditorState.commands.run(line);
        String saveError = EditorState.publish();
        show(saveError != null ? saveError : r.message(), r.error() || saveError != null ? RED : GREEN);
        if (fromBox && !r.error()) boxText = "";
        rebuildWidgets();
    }

    /** Long results (help) are split into lines at "  |  ". */
    private String[] lines() {
        return message.split("  \\|  ");
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private Button btn(String label, int x, int y, int w, String tip, Runnable r) {
        return Ui.button(label, x, y, w, tip, b -> r.run());
    }

    private net.minecraft.client.Minecraft mc() {
        return minecraft;
    }

    @Override
    public void onClose() {
        EditorState.publish();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        if (s() != null) Ui.panel(g, 6, TOP + 22, 8 + listWidth() - 28, TOP + 26 + rows() * ROW_H);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        EditorSession s = s();
        if (s == null || EditorState.session == null) {
            Ui.title(g, font, width, "✎", "Recording editor", "");
            Ui.message(g, font, "No recording is selected. Open My recordings (" + Ui.key("key.macrorecorder.settings")
                    + ") and click ✎ next to one.", RED, width / 2, height / 2 - 14, width - 20);
            return;
        }
        String name = s.program().name();
        Ui.title(g, font, width, "✎", "Editing \"" + Ui.fit(font, Ui.friendlyName(name), Math.max(60, width - 120)) + "\"",
                "Runs ×" + s.program().repetitions() + (s.undoCount() > 0 ? " · " + s.undoCount() + " changes you can undo" : "")
                        + " · changes are saved right away");
        if (s.segmentCount() > 0) {
            Segment seg = s.program().segments().get(s.segment());
            Placement pl = ProgramEdits.placementFor(s.program(), s.segment());
            g.text(font, Ui.fit(font, "Part " + (s.segment() + 1) + " of " + s.segmentCount() + " · " + seg.actions().size()
                    + " steps · starts at " + ActionText.pos(pl.origin())
                    + (seg.dimension() == null ? "" : " · " + seg.dimension().replace("minecraft:", "")), listWidth() - 60),
                    56, TOP + 6, GREY);
            if (seg.actions().isEmpty()) {
                g.text(font, Ui.fit(font, "This part is empty.", listWidth() - 34), 12, TOP + 28, Ui.WHITE);
                g.text(font, Ui.fit(font, "Type a step below (e.g. move 0 0 0), then Run.", listWidth() - 34), 12, TOP + 40, GREY);
            }
        }
        String[] ls = lines();
        for (int i = 0; i < ls.length; i++) {
            g.text(font, Ui.fit(font, ls[i], width - 16), 8, height - 40 - (ls.length - 1 - i) * 10, messageColor);
        }
    }
}
