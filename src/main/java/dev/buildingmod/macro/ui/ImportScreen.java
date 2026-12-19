package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.FileMacroLibrary;
import dev.buildingmod.macro.config.ShareFile;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * X8: recordings friends sent you. Lists .mcmacro (and old .json) files from config/macrorecorder/shared/
 * and config/macrorecorder/exports/, newest first, with name, author and size. "⇩ Add" puts one in
 * My recordings. Files can also be dragged onto the window. "Open folder" shows where to put them.
 */
public class ImportScreen extends Screen {
    private final LibraryScreen parent;
    private final List<Entry> files = new ArrayList<>();
    private String message = "";
    private int messageColor = Ui.RED;
    private int page;

    private record Entry(Path path, ShareFile.Info info, String error) {}

    public ImportScreen(LibraryScreen parent) {
        super(Component.literal("Import a recording"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 60) / Ui.ROW);
    }

    private int pages() {
        return Math.max(1, (files.size() + perPage() - 1) / perPage());
    }

    private static boolean isRecording(Path p) {
        String n = p.getFileName().toString().toLowerCase();
        return Files.isRegularFile(p) && (n.endsWith(ShareFile.EXT) || n.endsWith(".json"));
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (Exception e) {
            return 0;
        }
    }

    private void scan() {
        files.clear();
        List<Path> found = new ArrayList<>();
        for (Path dir : List.of(ConfigPaths.shared(), ConfigPaths.exports())) {
            try {
                Files.createDirectories(dir);
                try (Stream<Path> s = Files.list(dir)) {
                    s.filter(ImportScreen::isRecording).forEach(found::add);
                }
            } catch (Exception e) {
                show("Can't open the folder " + dir.getFileName() + ": " + e.getMessage(), Ui.RED);
            }
        }
        found.sort(Comparator.comparingLong(ImportScreen::modified).reversed());
        for (Path p : found) {
            try {
                files.add(new Entry(p, FileMacroLibrary.peek(p), null));
            } catch (Exception e) {
                files.add(new Entry(p, ShareFile.Info.unknown(p.getFileName().toString()), e.getMessage()));
            }
        }
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        scan();
        int cx = width / 2;
        page = Math.min(page, pages() - 1);
        int y = Ui.HEADER + 22;
        int from = page * perPage();
        for (int i = from; i < Math.min(files.size(), from + perPage()); i++) {
            Entry f = files.get(i);
            boolean have = Services.library instanceof FileMacroLibrary lib && lib.has(f.info().name());
            String tip = f.error() != null ? "This file can't be read: " + f.error()
                    : have ? "You already have a recording called \"" + f.info().name()
                            + "\". This adds a second copy with (2) after the name."
                            : "Add \"" + f.info().name() + "\" to My recordings.";
            var b = addRenderableWidget(Ui.button(have ? "Add again" : "⇩ Add", rowLeft() + rowW() - 2 - 62, y, 62, tip,
                    btn -> importFile(f.path())));
            b.active = f.error() == null;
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
        Ui.Cols fc = Ui.cols(width, 3, 120);
        addRenderableWidget(Ui.button("▤ Open folder", fc.x(0), by, fc.w(),
                "Open the \"shared\" folder on your computer. Put the files your friends send you in there.",
                b -> {
                    if (!SharedFiles.openFolder(ConfigPaths.shared())) {
                        show("Could not open it. The folder is .minecraft/config/macrorecorder/shared/", Ui.RED);
                    }
                }));
        addRenderableWidget(Ui.button("↻ Refresh", fc.x(1), by, fc.w(),
                "Look in the folder again (after you copied new files into it).", b -> {
                    show("", Ui.GREY);
                    rebuildWidgets();
                }));
        addRenderableWidget(Ui.button("Back", fc.x(2), by, fc.w(), "Go back without adding anything.", b -> onClose()));
    }

    private void importFile(Path f) {
        if (Services.library == null) return;
        try {
            MacroProgram p = Services.library.importFrom(f);
            parent.imported(p);
            onClose();
        } catch (Exception e) {
            show("This file could not be added: " + e.getMessage(), Ui.RED);
        }
    }

    /** Drag .mcmacro files from the desktop onto the window. */
    @Override
    public void onFilesDrop(List<Path> dropped) {
        SharedFiles.Result r = SharedFiles.importDropped(dropped);
        show(r.message(), r.ok() ? Ui.GREEN : Ui.RED);
        // My recordings caches its list: without this the dropped recording is missing after "Back" (F5).
        if (parent != null) parent.filesChanged();
        rebuildWidgets();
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
        int from = page * perPage();
        int y = Ui.HEADER + 22;
        for (int i = from; i < Math.min(files.size(), from + perPage()); i++) {
            Ui.row(g, rowLeft(), y - 2, rowLeft() + rowW(), y + 22, i, false);
            y += Ui.ROW;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⇩", "Import a recording",
                "Add a recording a friend sent you.");
        g.centeredText(font, Ui.fit(font, "Files from .minecraft/config/macrorecorder/shared/", width - 16), cx,
                Ui.HEADER + 6, Ui.GREY);
        if (files.isEmpty()) {
            Ui.empty(g, font, width, Ui.HEADER + 22, "⇩", "No files yet",
                    "Click \"Open folder\" and copy the .mcmacro file in,",
                    "then click \"Refresh\". Or drag it onto this window.");
        }
        int from = page * perPage();
        int y = Ui.HEADER + 22;
        for (int i = from; i < Math.min(files.size(), from + perPage()); i++) {
            Entry f = files.get(i);
            g.text(font, Ui.fit(font, Ui.friendlyName(f.info().name()), rowW() - 76), rowLeft() + 6, y + 1,
                    f.error() == null ? Ui.WHITE : Ui.RED);
            g.text(font, Ui.fit(font, details(f), rowW() - 76), rowLeft() + 6, y + 12, Ui.GREY);
            y += Ui.ROW;
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }

    /** "by Alex · 120 blocks · 2:30 long · tower.mcmacro" */
    static String details(Entry f) {
        if (f.error() != null) return "Can't read it: " + f.error();
        ShareFile.Info in = f.info();
        List<String> parts = new ArrayList<>();
        if (in.author() != null && !in.author().isBlank()) parts.add("by " + in.author());
        if (in.blocks() > 0) parts.add(in.blocks() + (in.blocks() == 1 ? " block" : " blocks"));
        if (in.seconds() >= 0) parts.add(in.seconds() / 60 + ":" + String.format("%02d", in.seconds() % 60) + " long");
        parts.add(f.path().getFileName().toString());
        return String.join(" · ", parts);
    }
}
