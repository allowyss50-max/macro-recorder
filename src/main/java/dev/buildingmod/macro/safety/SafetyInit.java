package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

/** W8 entry: registers the safety monitor and its own client events. Called by the lead's entry point. */
public final class SafetyInit {
    private SafetyInit() {}

    public static void init() {
        SafetyMonitorImpl monitor = new SafetyMonitorImpl();
        Services.safety = monitor;
        dev.buildingmod.macro.SafeTick.end("safety", mc -> {
            monitor.onEndTick(mc);
            // v1 raw playback (F7) has no executor: still leave below 1 heart.
            boolean executorRunning = Services.executor != null && Services.executor.isRunning();
            if (!executorRunning && MacroServices.playback.isPlaying() && mc.player != null
                    && Settings.disconnectBelowOneHeart && SafetyRules.healthTooLow(mc.player.getHealth())) {
                LowHealthExit.leave(mc, mc.player.getHealth());
            }
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> LowHealthExit.onScreenInit(mc, screen));
    }
}
