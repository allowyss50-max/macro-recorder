package dev.buildingmod.macro.schematic;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Lists the .litematic files in config/macrorecorder/schematics/. "Load here" imports one with its origin
 * at the player's feet and selects it, so the preview shows it and the wand can move/rotate it.
 * "Save" puts the selected schematic into the recording library.
 */
public class SchematicScreen extends Screen {
    private static final int WHITE = Ui.WHITE, GREY = Ui.GREY, GREEN = Ui.GREEN, RED = Ui.RED, ROW = Ui.ROW;

    private final List<Path> files = new ArrayList<>();
    private final Map<Path, Integer> rowY = new HashMap<>();
    private String message = "";
    private int messageColor = GREY;
    private int page;
    private MacroProgram loaded;
    private Path loadedFile;

    public SchematicScreen() {
        super(Component.literal("Schematics"));
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 70) / ROW);
    }

    private int pages() {
        return Math.max(1, (files.size() + perPage() - 1) / perPage());
    }

    private void reload() {
        files.clear();
        Path dir = SchematicInit.dir();
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".litematic"))
                    .sorted().forEach(files::add);
        } catch (Exception e) {
            show("Could not list the folder: " + e.getMessage(), RED);
        }
    }

    private static Button button(String label, int x, int y, int w, String tip, Button.OnPress onPress) {
        return Ui.button(label, x, y, w, tip, onPress);
    }

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        reload();
        rowY.clear();
        int cx = width / 2;
        page = Math.min(page, pages() - 1);
        int y = Ui.HEADER + 8;
        int from = page * perPage();
        for (int i = from; i < Math.min(files.size(), from + perPage()); i++) {
            Path f = files.get(i);
            rowY.put(f, y);
            addRenderableWidget(button(Ui.narrow(width) ? "⬇ Load" : "⬇ Load here", rowLeft() + rowW() - 2 - (Ui.narrow(width) ? 56 : 86), y,
                    Ui.narrow(width) ? 56 : 86,
                    "Put this build where you are standing and select it. You will see a preview you can move.", b -> load(f)));
            y += ROW;
        }
        int by = Ui.footerY(height);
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
        Ui.Cols fc = Ui.cols(width, 4, 100);
        boolean small = Ui.narrow(width);
        addRenderableWidget(button("↻ Refresh", fc.x(0), by, fc.w(), "Look in the folder again, after you copied new files into it.", b -> rebuildWidgets()));
        addRenderableWidget(button(small ? "☰ Save" : "☰ Save to my list", fc.x(1), by, fc.w(), "Keep the loaded build in My recordings, so you can queue it or play it later.", b -> save()));
        // v4 X4: build only some layers or a piece of the loaded schematic.
        addRenderableWidget(button(small ? "✂ Part" : "✂ Build a part", fc.x(2), by, fc.w(), "Build only some layers or one piece of the selected build.",
                b -> minecraft.gui.setScreen(new dev.buildingmod.macro.part.PartScreen(this))));
        addRenderableWidget(button("✔ Done", fc.x(3), by, fc.w(), "Close this screen.", b -> onClose()));
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private void load(Path f) {
        if (minecraft.player == null) return;
        BlockPos feet = minecraft.player.blockPosition();
        try {
            MacroProgram p = SchematicInit.IMPORTER.importFile(f, feet);
            int blocks = p.segments().stream().mapToInt(s -> s.actions().size()).sum();
            loaded = p;
            loadedFile = f;
            Services.selected = p;
            List<String> w = SchematicInit.IMPORTER.lastWarnings();
            show("Loaded \"" + p.name() + "\": " + blocks + " blocks. Check materials, then press " + Ui.key("key.macrorecorder.play") + " to build"
                    + (w.isEmpty() ? "" : ". " + w.get(0)), w.isEmpty() ? GREEN : GREY);
        } catch (Exception e) {
            show("Could not read " + f.getFileName() + ". Is it a Litematica .litematic file? (" + e.getMessage() + ")", RED);
        }
    }

    private void save() {
        if (loaded == null) {
            show("Click \"Load here\" on a file first.", RED);
            return;
        }
        if (Services.library == null) {
            show("My recordings could not load. Restart the game.", RED);
            return;
        }
        try {
            Services.library.save(loaded);
            show("Saved \"" + loaded.name() + "\" to My recordings.", GREEN);
        } catch (Exception e) {
            show("Could not save: " + e.getMessage(), RED);
        }
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(null);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int cx = width / 2;
        int i = 0;
        for (Map.Entry<Path, Integer> e : rowY.entrySet()) {
            boolean sel = loaded != null && loaded == Services.selected && e.getKey().equals(loadedFile);
            Ui.row(g, rowLeft(), e.getValue() - 2, rowLeft() + rowW(), e.getValue() + 22, i++, sel);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "♦", "Schematics", "Stand where it should go, then click Load.");
        if (files.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "♦", "No schematics found",
                    "Copy .litematic files into", ".minecraft/config/macrorecorder/schematics/", "then click Refresh.");
        }
        for (Map.Entry<Path, Integer> e : rowY.entrySet()) {
            String n = e.getKey().getFileName().toString();
            boolean sel = loaded != null && loaded == Services.selected && e.getKey().equals(loadedFile);
            g.text(font, (sel ? "▶ " : "") + Ui.fit(font, n, rowW() - (Ui.narrow(width) ? 78 : 108)), rowLeft() + 6, e.getValue() + 6, sel ? GREEN : WHITE);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
