package dev.buildingmod.macro.config;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.ui.CountdownHud;
import dev.buildingmod.macro.ui.SettingsScreen;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * W4 entry (called first by MacroRecorderClient): loads settings.json and item_sources.json,
 * registers the library in Services, the settings key (tap P, see keys.ComboKeys) and the setup recorder.
 */
public final class ConfigInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static KeyMapping settingsKey;

    private ConfigInit() {}

    public static void init() {
        try {
            SettingsStore.load(ConfigPaths.settings());
        } catch (Exception e) {
            LOG.warn("Could not read settings.json, using defaults", e);
        }
        try {
            ItemSources.load(ConfigPaths.itemSources());
        } catch (Exception e) {
            LOG.warn("Could not read item_sources.json", e);
        }
        Services.library = new FileMacroLibrary(ConfigPaths.library(), ConfigPaths.root().resolve("recordings"));
        dev.buildingmod.macro.keys.ComboKeys.load();

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "settings"));
        settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.macrorecorder.settings",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));

        SetupRecorder.register();
        CountdownHud.register();
        dev.buildingmod.macro.SafeTick.end("config", ConfigInit::onEndTick);
    }

    private static void onEndTick(Minecraft mc) {
        while (settingsKey.consumeClick()) {
            if (SetupRecorder.isActive()) {
                SetupRecorder.finish(mc);
            } else if (mc.gui.screen() == null) {
                mc.gui.setScreen(new SettingsScreen(null));
            }
        }
        SetupRecorder.tick(mc);
    }

    /** Saves settings.json; returns false (and logs) on failure. */
    public static boolean saveSettings() {
        try {
            SettingsStore.save(ConfigPaths.settings());
            return true;
        } catch (Exception e) {
            LOG.error("Could not save settings.json", e);
            return false;
        }
    }
}
