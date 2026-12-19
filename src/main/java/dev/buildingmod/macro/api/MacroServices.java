package dev.buildingmod.macro.api;

/**
 * Wiring point. Each thread replaces its stub with its real class HERE and nowhere else,
 * so the two PRs do not conflict.
 */
public final class MacroServices {
    private MacroServices() {}

    public static InputCapture capture = new dev.buildingmod.macro.capture.TickCapture();
    public static RecordingStore store = new dev.buildingmod.macro.capture.FileRecordingStore(
            net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("macrorecorder"));
    public static Playback playback = new dev.buildingmod.macro.playback.PlaybackEngine();
}
