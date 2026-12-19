package dev.buildingmod.macro.queue;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.MacroLibrary;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Pick a saved program from the library and add it to the end of the queue. */
public class QueueLibraryScreen extends Screen {
    private final QueueScreen parent;
    private final List<String> names = new ArrayList<>();
    private final List<Integer> rowY = new ArrayList<>();
    private int page;
    private String message = "";
    private int messageColor = QueueScreen.GREY;

    public QueueLibraryScreen(QueueScreen parent) {
        super(Component.literal("Add to the queue"));
        this.parent = parent;
    }

    private int perPage() {
        return Math.max(2, (height - Ui.HEADER - Ui.FOOTER - 50) / QueueScreen.ROW);
    }

    private int pages() {
        return Math.max(1, (names.size() + perPage() - 1) / perPage());
    }

    private int rowW() {
        return Ui.contentW(width, 392);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    @Override
    protected void init() {
        MacroLibrary lib = Services.library;
        if (names.isEmpty() && lib != null) {
            try {
                names.addAll(lib.names());
            } catch (Exception e) {
                message = "Could not read the library: " + e.getMessage();
                messageColor = QueueScreen.RED;
            }
        }
        rowY.clear();
        int cx = width / 2;
        page = Math.min(page, pages() - 1);
        int y = Ui.HEADER + 8;
        int from = page * perPage();
        for (int i = from; i < Math.min(names.size(), from + perPage()); i++) {
            String n = names.get(i);
            rowY.add(y);
            addRenderableWidget(QueueScreen.button("✚ Add", rowLeft() + rowW() - 62, y, 60, "Add it to the end of the queue. You can add it more than once.", b -> add(n)));
            y += QueueScreen.ROW;
        }
        int by = Ui.footerY(height);
        if (pages() > 1) {
            addRenderableWidget(QueueScreen.button("<", rowLeft(), by - 26, 20, "Previous page", b -> {
                page = (page + pages() - 1) % pages();
                rebuildWidgets();
            }));
            addRenderableWidget(QueueScreen.button(">", rowLeft() + rowW() - 20, by - 26, 20, "Next page", b -> {
                page = (page + 1) % pages();
                rebuildWidgets();
            }));
        }
        addRenderableWidget(QueueScreen.button("✔ Back", cx - 60, by, 120, "Go back to the queue.", b -> onClose()));
    }

    private void add(String name) {
        try {
            Optional<MacroProgram> p = Services.library.load(name);
            if (p.isEmpty()) {
                message = "\"" + name + "\" was not found.";
                messageColor = QueueScreen.RED;
                return;
            }
            QueueInit.queue().add(p.get());
            message = "Added \"" + Ui.friendlyName(name) + "\" ×" + p.get().repetitions() + " to the queue.";
            messageColor = QueueScreen.GREEN;
            parent.added(p.get());
        } catch (Exception e) {
            message = "Could not add: " + e.getMessage();
            messageColor = QueueScreen.RED;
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
        int cx = width / 2;
        for (int r = 0; r < rowY.size(); r++) Ui.row(g, rowLeft(), rowY.get(r) - 2, rowLeft() + rowW(), rowY.get(r) + 22, r, false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "✚", "Add to the queue", "Pick recordings to add to the end of the queue.");
        if (Services.library == null) {
            Ui.message(g, font, "The recordings list could not load. Restart the game.", Ui.RED, cx, Ui.HEADER + 20, width - 20);
            return;
        }
        if (names.isEmpty()) Ui.empty(g, font, width, Ui.HEADER + 16, "☰", "No saved recordings yet",
                "Save one in My recordings first, then come back.");
        int from = page * perPage();
        for (int r = 0; r < rowY.size(); r++) {
            g.text(font, Ui.fit(font, Ui.friendlyName(names.get(from + r)), rowW() - 76), rowLeft() + 6, rowY.get(r) + 6, QueueScreen.WHITE);
        }
        Ui.pageLabel(g, font, page, pages(), cx, Ui.footerY(height) - 20);
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 40, width - 20);
    }
}
