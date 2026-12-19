package dev.buildingmod.macro.exec;

import dev.buildingmod.macro.api.Services;

/** W2 module init, called by the entry point (MODULE_INITS). Hotkeys and HUD live in playback/. */
public final class ExecInit {
    private ExecInit() {}

    public static void init() {
        Services.executor = new ActionExecutor();
    }
}
