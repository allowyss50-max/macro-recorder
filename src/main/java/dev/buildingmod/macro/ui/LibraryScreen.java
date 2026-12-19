package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.MacroLibrary;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.FileMacroLibrary;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.config.ShareFile;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every saved program (config/macrorecorder/library/). Per row: repetitions -/+, Select (the one
 * F7 / the preview uses), Share (one .mcmacro file in config/macrorecorder/shared/ to send to a friend)
 * and Delete (click twice). Dropping .mcmacro files on the window imports them (X8).
 */
public class LibraryScreen extends Screen {
    private final Screen parent;
    private final List<String> names = new ArrayList<>();
    private final Map<String, Integer> reps = new HashMap<>();
    private final Map<String, Integer> rowY = new HashMap<>();
    private String confirmDelete = "";
    private String message = "";
    private int messageColor = Ui.GREY;
    private int page;

    public LibraryScreen(Screen parent) {
        super(Component.literal("My recordings"));
        this.parent = parent;
    }

    private static MacroLibrary lib() {
        return Services.library;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 70) / Ui.ROW);
    }

    private int pages() {
        return Math.max(1, (names.size() + perPage() - 1) / perPage());
    }

    private void reload() {
        names.clear();
        reps.clear();
        if (lib() == null) return;
        try {
            names.addAll(lib().names());
        } catch (Exception e) {
            show("Could not read the library: " + e.getMessage(), Ui.RED);
        }
    }

    private int repsOf(String name) {
        return reps.computeIfAbsent(name, n -> {
            try {
                return lib().load(n).map(MacroProgram::repetitions).orElse(1);
            } catch (Exception e) {
                return 1;
            }
        });
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    /** Content column: list rows go from rowLeft() to rowLeft() + rowW(). */
    private int rowW() {
        return Ui.contentW(width, 400);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    /** Where the name ends and where the ×N label sits, per visible row. */
    private int nameW = 110;
    private int repsX;

    @Override
    protected void init() {
        if (names.isEmpty()) reload();
        rowY.clear();
        page = Math.min(page, pages() - 1);
        boolean small = Ui.narrow(width);
        int y = Ui.HEADER + 8;
        int from = page * perPage();
        for (int i = from; i < Math.min(names.size(), from + perPage()); i++) {
            String n = names.get(i);
            rowY.put(n, y);
            Ui.RowLayout r = new Ui.RowLayout(rowLeft(), rowLeft() + rowW() - 2);
            boolean sure = n.equals(confirmDelete);
            addRenderableWidget(Ui.button(sure ? (small ? "✖?" : "Sure?") : (small ? "✖" : "Delete"), r.take(small ? 22 : 46), y,
                    small ? 22 : 46,
                    sure ? "Click again to delete it for good." : "Delete this recording. You will be asked to click twice.",
                    b -> delete(n)));
            addRenderableWidget(Ui.button(small ? "⇪" : "⇪ Share", r.take(small ? 20 : 50), y, small ? 20 : 50,
                    "Share: make one file of this recording (" + ShareFile.fileName(n) + ") that you can send to a friend."
                            + " It also works as a backup.", b -> share(n)));
            addRenderableWidget(Ui.button(small ? "✎" : "✎ Edit", r.take(small ? 20 : 42), y, small ? 20 : 42,
                    "Edit: open this recording in the editor to change it.", b -> edit(n)));
            addRenderableWidget(Ui.button(small ? "▶" : "Select", r.take(small ? 20 : 44), y, small ? 20 : 44,
                    "Select: this one plays when you press " + Ui.key("key.macrorecorder.play")
                            + ", and the preview shows it.", b -> select(n)));
            r.gap(4);
            addRenderableWidget(Ui.button("+", r.take(16), y, 16, "Run it one time more.", b -> changeReps(n, +1)));
            repsX = r.take(26) + 13;
            addRenderableWidget(Ui.button("-", r.take(16), y, 16, "Run it one time less.", b -> changeReps(n, -1)));
            nameW = r.textW();
            y += Ui.ROW;
        }
        int by = Ui.footerY(height);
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
        Ui.Cols c = Ui.cols(width, 3, 124);
        addRenderableWidget(Ui.button(small ? "✚ Save last" : "✚ Save last recording", c.x(0), by, c.w(),
                "Put the recording you made last (with " + Ui.key("key.macrorecorder.record")
                        + ") into this list so you can keep it, repeat it and share it.", b -> addLatest()));
        addRenderableWidget(Ui.button(small ? "⇩ Import" : "⇩ Import file…", c.x(1), by, c.w(),
                "Add a recording a friend sent you (a .mcmacro file). You can also drag the file onto this window.",
                b -> minecraft.gui.setScreen(new ImportScreen(this))));
        addRenderableWidget(Ui.button("✔ Done", c.x(2), by, c.w(), "Go back.", b -> onClose()));
    }

    private void changeReps(String name, int delta) {
        try {
            Optional<MacroProgram> p = lib().load(name);
            if (p.isEmpty()) return;
            int r = Math.max(1, Math.min(10_000, p.get().repetitions() + delta));
            MacroProgram updated = ProgramCodec.withRepetitions(p.get(), r);
            lib().save(updated);
            reps.put(name, r);
            MacroProgram sel = Services.selected;
            if (sel != null && sel.name().equals(name)) Services.selected = updated;
        } catch (Exception e) {
            show("Could not save: " + e.getMessage(), Ui.RED);
        }
    }

    private void select(String name) {
        try {
            Services.selected = lib().load(name).orElse(null);
            show(Services.selected == null ? "That recording is gone. Maybe it was deleted." : "\"" + Ui.friendlyName(name) + "\" is ready. Press "
                    + Ui.key("key.macrorecorder.play") + " in game to play it.", Services.selected == null ? Ui.RED : Ui.GREEN);
        } catch (Exception e) {
            show("Could not load: " + e.getMessage(), Ui.RED);
        }
    }

    /** Selects the program and opens V7's recording editor on it. */
    private void edit(String name) {
        try {
            MacroProgram p = lib().load(name).orElse(null);
            if (p == null) {
                show("That recording is gone. Maybe it was deleted.", Ui.RED);
                return;
            }
            Services.selected = p;
            dev.buildingmod.macro.editor.EditorInit.open(minecraft);
        } catch (Exception e) {
            show("Could not open the editor: " + e.getMessage(), Ui.RED);
        }
    }

    /** X8: one .mcmacro file in config/macrorecorder/shared/, then show it in the file explorer. */
    private void share(String name) {
        try {
            Path file;
            if (lib() instanceof FileMacroLibrary f) {
                file = f.share(name, SharedFiles.author(), ConfigPaths.shared());
            } else {
                file = ConfigPaths.shared().resolve(ShareFile.fileName(name));
                lib().exportTo(name, file);
            }
            show("Made " + file.getFileName() + ". The folder is opening: send that file to your friend.", Ui.GREEN);
            SharedFiles.openFolder(ConfigPaths.shared());
        } catch (Exception e) {
            show("Could not make the file: " + e.getMessage(), Ui.RED);
        }
    }

    /** X8: drag .mcmacro files from the desktop onto the game window to add them. */
    @Override
    public void onFilesDrop(List<Path> files) {
        SharedFiles.Result r = SharedFiles.importDropped(files);
        show(r.message(), r.ok() ? Ui.GREEN : Ui.RED);
        names.clear();
        rebuildWidgets();
    }

    private void delete(String name) {
        if (!name.equals(confirmDelete)) {
            confirmDelete = name;
            rebuildWidgets();
            return;
        }
        confirmDelete = "";
        try {
            lib().delete(name);
            MacroProgram sel = Services.selected;
            if (sel != null && sel.name().equals(name)) Services.selected = null;
            show("Deleted \"" + Ui.friendlyName(name) + "\".", Ui.GREY);
        } catch (Exception e) {
            show("Delete failed: " + e.getMessage(), Ui.RED);
        }
        names.clear();
        rebuildWidgets();
    }

    /** Puts the newest raw recording (F6) into the library so it can be named, exported and repeated. */
    private void addLatest() {
        try {
            Optional<Recording> r = MacroServices.store.loadLatest();
            if (r.isEmpty()) {
                show("You haven't recorded anything yet. Press " + Ui.key("key.macrorecorder.record") + " in game to start recording.", Ui.RED);
                return;
            }
            String name = lib() instanceof FileMacroLibrary f ? f.freeName(r.get().name()) : r.get().name();
            // With W1's extractor the program gets segments (movable with the wand); otherwise raw only.
            MacroProgram base = Services.extractor != null ? Services.extractor.programFor(r.get())
                    : ProgramCodec.fromRecording(r.get(), Settings.repetitions);
            MacroProgram p = ProgramCodec.renamed(base, name);
            lib().save(p);
            show("Saved as \"" + Ui.friendlyName(name) + "\".", Ui.GREEN);
            names.clear();
            rebuildWidgets();
        } catch (Exception e) {
            show("Could not add: " + e.getMessage(), Ui.RED);
        }
    }

    void imported(MacroProgram p) {
        show("Imported \"" + p.name() + "\".", Ui.GREEN);
        names.clear();
    }

    /** Files were added from the Import screen (dragged onto it): read the list again when we come back. */
    void filesChanged() {
        names.clear();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int cx = width / 2;
        MacroProgram sel = Services.selected;
        int i = 0;
        for (String n : names) {
            Integer y = rowY.get(n);
            if (y == null) continue;
            Ui.row(g, rowLeft(), y - 2, rowLeft() + rowW(), y + 22, i++, sel != null && sel.name().equals(n));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "☰", "My recordings",
                "Green ▶ = plays when you press " + Ui.key("key.macrorecorder.play")
                        + ". ×2 = it runs 2 times.");
        if (lib() == null) {
            Ui.message(g, font, "The recordings list could not load. Restart the game; if it stays, send Claude the log.",
                    Ui.RED, cx, Ui.HEADER + 20, width - 20);
            return;
        }
        if (names.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 16, "☰", "No saved recordings yet",
                    "1. Press " + Ui.key("key.macrorecorder.record") + " in game, do something, press it again.",
                    "2. Come back here and click \"Save last\".");
        }
        MacroProgram sel = Services.selected;
        for (Map.Entry<String, Integer> e : rowY.entrySet()) {
            String n = e.getKey();
            boolean selected = sel != null && sel.name().equals(n);
            String shown = (selected ? "▶ " : "") + Ui.friendlyName(n);
            g.text(font, Ui.fit(font, shown, nameW), rowLeft() + 6, e.getValue() + 6, selected ? Ui.GREEN : Ui.WHITE);
            g.centeredText(font, "×" + repsOf(n), repsX, e.getValue() + 6, Ui.GOLD);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
