package dev.buildingmod.macro.config;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/** Every file W4 owns lives under config/macrorecorder/. */
public final class ConfigPaths {
    private ConfigPaths() {}

    public static Path root() {
        return FabricLoader.getInstance().getConfigDir().resolve("macrorecorder");
    }

    public static Path settings() {
        return root().resolve("settings.json");
    }

    public static Path library() {
        return root().resolve("library");
    }

    /** Export target and import source; share these files between computers. */
    public static Path exports() {
        return root().resolve("exports");
    }

    /** X8: shareable .mcmacro files. "Share" writes here; friends drop received files here to import them. */
    public static Path shared() {
        return root().resolve("shared");
    }

    public static Path itemSources() {
        return root().resolve("item_sources.json");
    }

    /** Last-seen contents of source chests (V2 materials). */
    public static Path chestContents() {
        return root().resolve("chest_contents.json");
    }
}
