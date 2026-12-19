package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.config.ConfigPaths;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * UI polish entry: the top-left status badge and the welcome screen that opens once, the first
 * time you are in a world with the mod (it can be opened again with "Help" in settings).
 */
public final class UiInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static boolean welcomeChecked;

    private UiInit() {}

    public static void init() {
        StatusHud.register();
        Notice.register();
        dev.buildingmod.macro.SafeTick.end("ui", UiInit::onEndTick);
    }

    private static Path marker() {
        return ConfigPaths.root().resolve("welcome_seen");
    }

    private static void onEndTick(Minecraft mc) {
        if (welcomeChecked || mc.player == null || mc.gui.screen() != null) return;
        welcomeChecked = true;
        Path m = marker();
        if (Files.exists(m)) return;
        try {
            Files.createDirectories(m.getParent());
            Files.writeString(m, "The welcome screen was shown. Delete this file to see it again.\n");
        } catch (Exception e) {
            LOG.warn("Could not write {}", m, e);
        }
        mc.gui.setScreen(new WelcomeScreen(null));
    }
}
