package dev.buildingmod.macro.resume;

import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * X2: "Your build was interrupted". Opens by itself when you join the server or world where a build
 * stopped by accident, and from the Tools tab ("↻ Continue build"). Continue / Not now / Forget it.
 */
public class ResumeScreen extends Screen {
    private final Screen parent;
    private ResumeStore.Saved saved;
    private boolean loaded;
    private boolean confirmForget;
    private String message = "";
    private int messageColor = Ui.GREY;

    /** saved = null: load it from disk (Tools button). */
    public ResumeScreen(Screen parent, ResumeStore.Saved saved) {
        super(Component.literal("Continue your build"));
        this.parent = parent;
        this.saved = saved;
        this.loaded = saved != null;
    }

    @Override
    protected void init() {
        if (!loaded) {
            loaded = true;
            ResumeStore store = ResumeTracker.INSTANCE.store();
            try {
                saved = store == null ? null : store.load();
            } catch (RuntimeException e) {
                saved = null;
            }
        }
        int cx = width / 2;
        int by = Ui.footerY(height);
        if (saved == null) {
            addRenderableWidget(Ui.button("Back", cx - 50, by, 100, "Close this screen.", b -> onClose()));
            return;
        }
        Ui.Cols fc = Ui.cols(width, 3, 130);
        boolean small = Ui.narrow(width);
        Button go = addRenderableWidget(Ui.button(small ? "▶ Continue" : "▶ Continue building", fc.x(0), by, fc.w(),
                "Start the build again from where it stopped. Blocks that are already there are skipped.",
                b -> doContinue()));
        String block = blocker();
        go.active = block.isEmpty();
        if (!block.isEmpty() && message.isEmpty()) {
            message = block;
            messageColor = Ui.GOLD;
        }
        addRenderableWidget(Ui.button("Not now", fc.x(1), by, fc.w(),
                "Close this. The build stays saved and you get asked again next time you join.", b -> onClose()));
        addRenderableWidget(Ui.button(confirmForget ? (small ? "Sure?" : "Sure? Click again") : "✖ Forget it", fc.x(2), by, fc.w(),
                "Delete the saved build. You can still start it from the beginning in My recordings.",
                b -> doForget()));
    }

    /** Why Continue is not possible right now ("" = it is). */
    private String blocker() {
        if (minecraft == null || minecraft.player == null) return "Join a world to continue the build.";
        String here = ResumeTracker.worldKey(minecraft);
        if (!saved.state().sameWorld(here)) {
            return "This build was on " + ResumeTracker.worldText(saved.state().world()) + ". Join it there to continue.";
        }
        if (dev.buildingmod.macro.api.Services.executor != null && dev.buildingmod.macro.api.Services.executor.isRunning()) {
            return "Something is already running. Stop it first (" + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.stop") + ").";
        }
        return "";
    }

    private void doContinue() {
        String err = ResumeTracker.continueBuild(minecraft, saved);
        if (err.isEmpty()) {
            minecraft.gui.setScreen(null); // back to the game, the build is running
            return;
        }
        message = err;
        messageColor = Ui.RED;
        rebuildWidgets();
    }

    private void doForget() {
        if (!confirmForget) {
            confirmForget = true;
            rebuildWidgets();
            return;
        }
        ResumeTracker.INSTANCE.forget();
        saved = null;
        confirmForget = false;
        message = "✔ Forgotten. Start it again from My recordings whenever you like.";
        messageColor = Ui.GREEN;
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
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        if (saved == null) {
            Ui.title(g, font, width, "↻", "Continue build", "Nothing to continue: no build stopped by accident.");
            String text = message.isEmpty()
                    ? "A build that stopped by accident waits here."
                    : message;
            Ui.message(g, font, text, message.isEmpty() ? Ui.GREY : messageColor, cx, height / 2, width - 40);
            return;
        }
        ResumeState s = saved.state();
        Ui.title(g, font, width, "↻", "Your build was interrupted", "Want to carry on where it stopped?");

        int left = Math.max(8, cx - 170);
        int right = Math.min(width - 8, cx + 170);
        int y = Ui.HEADER + 10;
        Ui.panel(g, left, y, right, y + 92);
        int x = left + 8;
        int w = right - left - 16;
        g.text(font, Ui.fit(font, "\"" + Ui.friendlyName(s.name()) + "\"", w), x, y + 8, Ui.WHITE);

        // progress bar
        int barY = y + 24;
        g.fill(x, barY, x + w, barY + 10, 0xFF2A2A33);
        g.fill(x, barY, x + (int) Math.round(w * s.progress()), barY + 10, 0xFF3FA650);
        g.outline(x, barY, w, 10, 0x80FFFFFF);
        String done = s.percent() + " done" + (s.roundText().isEmpty() ? "" : ", " + s.roundText())
                + (s.fixing() ? " (fixing wrong blocks)" : s.clearing() ? " (clearing the area)" : "");
        g.text(font, Ui.fit(font, done, w), x, barY + 14, Ui.GOLD);

        g.text(font, Ui.fit(font, s.whyText(), w), x, y + 54, Ui.GREY);
        g.text(font, Ui.fit(font, "Saved " + ResumeState.ago(s.savedAt(), System.currentTimeMillis())
                + " on " + ResumeTracker.worldText(s.world()) + ".", w), x, y + 66, Ui.GREY);
        g.text(font, Ui.fit(font, "It walks back by itself and skips blocks that are already there.", w), x, y + 78, Ui.DIM);

        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 18, width - 20);
    }
}
