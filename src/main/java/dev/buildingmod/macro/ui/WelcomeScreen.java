package dev.buildingmod.macro.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Welcome / help screen: what the mod does in one sentence and every key, read live from the
 * key settings (so it is right even after you change a key). Opens once on the first world
 * join and from the "Help" button in settings.
 */
public class WelcomeScreen extends Screen {
    private final Screen parent;

    /** {mapping name, what it does}. */
    private static final String[][] MAIN_KEYS = {
            {"key.macrorecorder.record", "Record. Press again to stop."},
            {"key.macrorecorder.play", "Play it again. Press again to stop."},
            {"key.macrorecorder.loop", "Loop: repeat until you stop it."},
            {"key.macrorecorder.pause", "Pause / continue."},
            {"key.macrorecorder.stop", "STOP everything right now."},
    };
    private static final String[][] SCREEN_KEYS = {
            {"key.macrorecorder.settings", "Settings + all tools"},
            {"key.macrorecorder.open_queue", "Task queue"},
            {"key.macrorecorder.schematic", "Schematics"},
            {"key.macrorecorder.editor.open", "Recording editor"},
            {"key.macrorecorder.record_home", "Save a home"},
            {"key.macrorecorder.preview.toggle", "Show the preview"},
    };

    public WelcomeScreen(Screen parent) {
        super(Component.literal("Welcome to Macro Recorder!"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int by = Ui.footerY(height);
        addRenderableWidget(Ui.button("✔ Got it, let's go!", cx - 154, by, 150,
                "Close this and start playing. Open it again any time with Settings → Help.", b -> onClose()));
        addRenderableWidget(Ui.button("⚙ Open settings", cx + 4, by, 150,
                "Open the settings, where every tool of the mod has a button.",
                b -> minecraft.gui.setScreen(new SettingsScreen(parent))));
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
        Ui.title(g, font, width, "★", "Welcome to Macro Recorder!",
                "It copies what you do and does it again for you.");
        int left = Math.max(8, width / 2 - 170);
        int right = Math.min(width - 8, width / 2 + 170);
        int y = Ui.HEADER + 8;

        Ui.section(g, font, "The main keys", left, y, right);
        y += 14;
        for (String[] k : MAIN_KEYS) {
            int kw = Ui.keycap(g, font, Ui.key(k[0]), left, y);
            g.text(font, Ui.fit(font, k[1], right - left - 70), left + Math.max(kw, 26) + 6, y + 3, Ui.WHITE);
            y += 15;
        }

        y += 4;
        Ui.section(g, font, "Open a screen", left, y, right);
        y += 14;
        int colW = (right - left) / 2;
        for (int i = 0; i < SCREEN_KEYS.length; i++) {
            int x = left + (i % 2) * colW;
            int yy = y + (i / 2) * 15;
            int kw = Ui.keycap(g, font, Ui.key(SCREEN_KEYS[i][0]), x, yy);
            g.text(font, Ui.fit(font, SCREEN_KEYS[i][1], colW - Math.max(kw, 26) - 10), x + Math.max(kw, 26) + 6,
                    yy + 3, Ui.WHITE);
        }
        y += ((SCREEN_KEYS.length + 1) / 2) * 15 + 4;

        String p = Ui.key("key.macrorecorder.settings");
        String tip = "Hold " + p + " and press the second key. Tap " + p + " alone for the settings; "
                + "change any key there on the ⌨ Keys tab.";
        if (y + 20 < height - Ui.FOOTER) {
            g.textWithWordWrap(font, Component.literal(tip), left, y, right - left, Ui.GREY);
        }
    }
}
