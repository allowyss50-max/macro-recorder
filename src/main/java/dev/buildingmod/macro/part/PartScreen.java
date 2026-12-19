package dev.buildingmod.macro.part;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "✂ Build a part": choose which layers (and, if you like, which piece seen from above) of the selected
 * build to make. "Use this part" selects the cut-down build, so F7, the preview, the material check and
 * the end-of-build check all use only that part. "Whole build" goes back to everything.
 *
 * Numbers are counted from 1: layer 1 is the bottom layer, column 1 the west edge, row 1 the north edge.
 */
public class PartScreen extends Screen {
    private static final int Y = 0, X = 1, Z = 2;
    private static final String[] LABEL = {"Layers", "West → East", "North → South"};
    private static final String[] TIP = {
            "Layer 1 is the bottom layer of the build. Example: from 1 to 3 builds only the 3 bottom layers.",
            "Columns from the west side (1) to the east side. Leave it at all of them to build the whole width.",
            "Rows from the north side (1) to the south side. Leave it at all of them to build the whole length."};
    private static final String[] SHORT_LABEL = {"Layers", "W → E", "N → S"};
    private static final int MAP = 120;

    private final Screen parent;
    private MacroProgram whole;
    private List<BlockPos> placed = List.of();
    private PartFilter.Box box;
    /** Chosen part, 1-based and inclusive: lo[axis]..hi[axis]. */
    private final int[] lo = new int[3], hi = new int[3], size = new int[3];
    private final EditBox[] loBox = new EditBox[3], hiBox = new EditBox[3];
    private boolean[][] mapCells = new boolean[0][0];
    private int partCount;
    private String message = "";
    private int messageColor = Ui.GREY;

    public PartScreen(Screen parent) {
        super(Component.literal("Build a part"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        MacroProgram w = PartInit.wholeOfSelected();
        if (w != whole) load(w);
        int cx = width / 2;
        int top = Ui.HEADER + 30;
        if (box != null) {
            int x0 = ctlX();
            for (int a = 0; a < 3; a++) {
                int y = top + a * 26;
                final int axis = a;
                addRenderableWidget(Ui.button("-", x0, y, 18, "One less", b -> step(axis, true, -1)));
                loBox[a] = number(x0 + 20, y, lo[a], TIP[a], v -> set(axis, true, v));
                addRenderableWidget(Ui.button("+", x0 + 54, y, 18, "One more", b -> step(axis, true, 1)));
                addRenderableWidget(Ui.button("-", x0 + 90, y, 18, "One less", b -> step(axis, false, -1)));
                hiBox[a] = number(x0 + 110, y, hi[a], TIP[a], v -> set(axis, false, v));
                addRenderableWidget(Ui.button("+", x0 + 144, y, 18, "One more", b -> step(axis, false, 1)));
            }
            int qy = top + 3 * 26 + 4;
            Ui.Cols q = Ui.cols(left(), mapX() - 8 - left(), 3, 84, 3);
            boolean small = Ui.narrow(width);
            addRenderableWidget(Ui.button(small ? "▼ Lower" : "▼ Layer below", q.x(0), qy, q.w(),
                    "Pick only one layer, then the next one down each time you click (from all layers: the bottom one).", b -> oneLayer(-1)));
            addRenderableWidget(Ui.button(small ? "Upper ▲" : "Layer above ▲", q.x(1), qy, q.w(),
                    "Pick only one layer, then the next one up each time you click (from all layers: the bottom one).", b -> oneLayer(1)));
            addRenderableWidget(Ui.button(small ? "All" : "Everything", q.x(2), qy, q.w(),
                    "Choose all layers and the whole width and length again.", b -> reset()));
        }
        int by = Ui.footerY(height);
        Ui.Cols fc = Ui.cols(width, 3, 124);
        addRenderableWidget(Ui.button(Ui.narrow(width) ? "✔ Use it" : "✔ Use this part", fc.x(0), by, fc.w(),
                "Select only this part. Then press " + Ui.key("key.macrorecorder.play") + " to build it.", b -> use()));
        addRenderableWidget(Ui.button("Whole build", fc.x(1), by, fc.w(),
                "Go back to building everything.", b -> useWhole()));
        addRenderableWidget(Ui.button("Back", fc.x(2), by, fc.w(), "Close this screen without changing anything.", b -> onClose()));
    }

    private EditBox number(int x, int y, int value, String tip, java.util.function.IntConsumer onChange) {
        EditBox e = new EditBox(font, x + 1, y + 1, 30, 18, Component.literal("Number"));
        e.setMaxLength(4);
        e.setValue(Integer.toString(value));
        e.setResponder(v -> {
            try {
                onChange.accept(Integer.parseInt(v.trim()));
            } catch (NumberFormatException ignored) {
                // half-typed: wait for a number
            }
        });
        addRenderableWidget(Ui.tip(e, tip));
        return e;
    }

    private void load(MacroProgram w) {
        whole = w;
        placed = PartFilter.placed(w);
        box = PartFilter.boxOf(placed);
        if (box == null) return;
        size[Y] = box.sizeY();
        size[X] = box.sizeX();
        size[Z] = box.sizeZ();
        PartFilter.Box last = PartInit.whole == w ? PartInit.lastBox : null;
        if (last != null) {
            lo[Y] = last.minY() - box.minY() + 1;
            hi[Y] = last.maxY() - box.minY() + 1;
            lo[X] = last.minX() - box.minX() + 1;
            hi[X] = last.maxX() - box.minX() + 1;
            lo[Z] = last.minZ() - box.minZ() + 1;
            hi[Z] = last.maxZ() - box.minZ() + 1;
            for (int a = 0; a < 3; a++) clamp(a);
        } else {
            for (int a = 0; a < 3; a++) {
                lo[a] = 1;
                hi[a] = size[a];
            }
        }
        update();
    }

    private void clamp(int a) {
        lo[a] = Math.max(1, Math.min(size[a], lo[a]));
        hi[a] = Math.max(1, Math.min(size[a], hi[a]));
    }

    /** From the number box: keep the other end, but never let from go above to. */
    private void set(int a, boolean low, int v) {
        if (low) lo[a] = v;
        else hi[a] = v;
        clamp(a);
        // A number that was too big or too small stops at the nearest possible one; show that in the box too.
        boolean typedChanged = (low ? lo[a] : hi[a]) != v;
        if (lo[a] > hi[a]) {
            if (low) hi[a] = lo[a];
            else lo[a] = hi[a];
        }
        refreshBoxes(a, typedChanged ? null : low);
        update();
    }

    private void step(int a, boolean low, int d) {
        if (low) lo[a] += d;
        else hi[a] += d;
        clamp(a);
        if (lo[a] > hi[a]) {
            if (low) hi[a] = lo[a];
            else lo[a] = hi[a];
        }
        refreshBoxes(a, null);
        update();
    }

    /** Write the numbers back into the boxes (skip = the box being typed in). */
    private void refreshBoxes(int a, Boolean skipLow) {
        if (loBox[a] != null && !Boolean.TRUE.equals(skipLow)) setQuiet(loBox[a], lo[a]);
        if (hiBox[a] != null && !Boolean.FALSE.equals(skipLow)) setQuiet(hiBox[a], hi[a]);
    }

    private static void setQuiet(EditBox e, int v) {
        String s = Integer.toString(v);
        if (!s.equals(e.getValue())) e.setValue(s);
    }

    private void oneLayer(int dir) {
        if (box == null) return;
        int l = dir < 0 ? (lo[Y] == hi[Y] ? lo[Y] - 1 : lo[Y]) : (lo[Y] == hi[Y] ? hi[Y] + 1 : hi[Y]);
        // From "all layers" both buttons start at the bottom layer, so "Layer above" can then go up one by one.
        if (lo[Y] == 1 && hi[Y] == size[Y] && size[Y] > 1) l = 1;
        l = Math.max(1, Math.min(size[Y], l));
        lo[Y] = hi[Y] = l;
        refreshBoxes(Y, null);
        update();
    }

    private void reset() {
        if (box == null) return;
        for (int a = 0; a < 3; a++) {
            lo[a] = 1;
            hi[a] = size[a];
            refreshBoxes(a, null);
        }
        update();
    }

    private PartFilter.Box chosen() {
        return new PartFilter.Box(box.minX() + lo[X] - 1, box.minY() + lo[Y] - 1, box.minZ() + lo[Z] - 1,
                box.minX() + hi[X] - 1, box.minY() + hi[Y] - 1, box.minZ() + hi[Z] - 1);
    }

    /** Count the blocks in the part and redraw the map (top view of the chosen layers). */
    private void update() {
        if (box == null) return;
        PartFilter.Box part = chosen();
        partCount = PartFilter.count(placed, part);
        int cw = Math.min(MAP, size[X]), ch = Math.min(MAP, size[Z]);
        boolean[][] cells = new boolean[cw][ch];
        for (BlockPos p : placed) {
            if (p.getY() < part.minY() || p.getY() > part.maxY()) continue;
            int i = (int) ((long) (p.getX() - box.minX()) * cw / size[X]);
            int j = (int) ((long) (p.getZ() - box.minZ()) * ch / size[Z]);
            cells[i][j] = true;
        }
        mapCells = cells;
        if (!message.isEmpty() && messageColor != Ui.GREEN) message = "";
    }

    private void use() {
        if (box == null) {
            show(whole == null ? "Nothing is selected. Load a schematic (" + Ui.key("key.macrorecorder.schematic")
                    + ") or pick a recording in My recordings (" + Ui.key("key.macrorecorder.settings") + ") first."
                    : "This build does not place any blocks, so it has no layers to choose from.", Ui.RED);
            return;
        }
        if (partCount == 0) {
            show("There are no blocks in this part. Choose more layers or a bigger piece.", Ui.RED);
            return;
        }
        PartFilter.Box part = chosen();
        if (part.equals(box)) {
            useWhole();
            return;
        }
        MacroProgram cut = PartFilter.filter(whole, part, PartFilter.suffix(box, part));
        PartInit.select(whole, cut, part);
        show("Selected \"" + cut.name() + "\": " + partCount + " blocks. Press " + Ui.key("key.macrorecorder.play")
                + " to build it.", Ui.GREEN);
    }

    private void useWhole() {
        if (whole == null) {
            show("Nothing is selected.", Ui.RED);
            return;
        }
        PartInit.selectWhole(whole);
        if (box != null) reset();
        show("The whole build \"" + whole.name() + "\" is selected again (" + placed.size() + " blocks).", Ui.GREEN);
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private int contentW() {
        return Ui.contentW(width, 440);
    }

    private int left() {
        return Ui.left(width, contentW());
    }

    /** x of the first "-" button of the from/to rows (labels are left of it). */
    private int ctlX() {
        return left() + (Ui.narrow(width) ? 46 : 84);
    }

    /** The map sits right of the from/to rows ("of N" is only shown when there is room). */
    private int mapX() {
        return ctlX() + (Ui.narrow(width) ? 168 : 206);
    }

    /** Side of the square the map may use. */
    private int mapSize() {
        int byWidth = left() + contentW() - 4 - mapX();
        int byHeight = height - Ui.FOOTER - 30 - mapY();
        return Math.max(24, Math.min(MAP, Math.min(byWidth, byHeight)));
    }

    private int mapY() {
        return Ui.HEADER + 30;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        if (box == null) return;
        int mx = mapX(), my = mapY();
        int cw = mapCells.length, ch = cw == 0 ? 0 : mapCells[0].length;
        if (cw == 0 || ch == 0) return;
        // cells as big as fits, same scale both ways
        int S = mapSize(), most = Math.max(cw, ch);
        int w = cw * S / most, h = ch * S / most;
        Ui.panel(g, mx - 2, my - 2, mx + w + 2, my + h + 2);
        PartFilter.Box part = chosen();
        int i1 = (int) ((long) (part.minX() - box.minX()) * cw / size[X]);
        int i2 = (int) ((long) (part.maxX() - box.minX()) * cw / size[X]);
        int j1 = (int) ((long) (part.minZ() - box.minZ()) * ch / size[Z]);
        int j2 = (int) ((long) (part.maxZ() - box.minZ()) * ch / size[Z]);
        for (int i = 0; i < cw; i++) {
            for (int j = 0; j < ch; j++) {
                boolean in = i >= i1 && i <= i2 && j >= j1 && j <= j2;
                int color = mapCells[i][j] ? (in ? 0xFF6BE07A : 0xFF4A4A55) : (in ? 0x406BE07A : 0x00000000);
                if (color != 0) g.fill(mx + i * S / most, my + j * S / most, mx + Math.max(i * S / most + 1, (i + 1) * S / most),
                        my + Math.max(j * S / most + 1, (j + 1) * S / most), color);
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "✂", "Build a part", "Build only some layers, or one piece, of the selected build.");
        if (whole == null) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "✂", "Nothing is selected",
                    "Load a schematic (" + Ui.key("key.macrorecorder.schematic") + ") or pick a recording",
                    "in My recordings (" + Ui.key("key.macrorecorder.settings") + ") first.");
        } else if (box == null) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "✂", "No blocks to build",
                    "\"" + Ui.fit(font, Ui.friendlyName(whole.name()), 200) + "\" does not place any blocks.");
        } else {
            String dims = "  ·  " + size[X] + " wide, " + size[Y] + " high, " + size[Z] + " long";
            g.centeredText(font, Ui.fit(font, Ui.friendlyName(whole.name()), Math.max(40, width - 16 - font.width(dims))) + dims,
                    cx, Ui.HEADER + 8, Ui.WHITE);
            int top = Ui.HEADER + 30;
            for (int a = 0; a < 3; a++) {
                int y = top + a * 26;
                g.text(font, Ui.narrow(width) ? SHORT_LABEL[a] : LABEL[a], left() + 4, y + 6, Ui.GOLD);
                g.text(font, "to", ctlX() + 76, y + 6, Ui.GREY);
                if (!Ui.narrow(width)) g.text(font, "of " + size[a], ctlX() + 166, y + 6, Ui.DIM);
            }
            int ty = top + 3 * 26 + 30;
            String layers = lo[Y] == hi[Y] ? "layer " + lo[Y] + " (y " + (box.minY() + lo[Y] - 1) + ")"
                    : "layers " + lo[Y] + " to " + hi[Y] + " (y " + (box.minY() + lo[Y] - 1) + " to " + (box.minY() + hi[Y] - 1) + ")";
            int tw = mapX() - 8 - left();
            g.text(font, Ui.fit(font, "This part: " + partCount + " of " + placed.size() + " blocks, " + layers, tw), left() + 4, ty, Ui.WHITE);
            g.text(font, Ui.fit(font, "Map: seen from above. Green = what gets built.", tw), left() + 4, ty + 12, Ui.GREY);
            g.text(font, "N ↑", mapX(), mapY() - 12, Ui.GREY);
        }
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 16, width - 20);
    }
}
