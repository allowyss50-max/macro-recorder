package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

/**
 * Below 1 heart: stop everything and leave the world. On a server the client closes its connection
 * with the reason; in singleplayer the same disconnect stops the integrated server, which saves the
 * world. Vanilla then shows the reason on the "disconnected" screen, which stays until clicked.
 * If the title screen opens without that screen having been seen, a warning is shown there instead.
 */
final class LowHealthExit {
    private LowHealthExit() {}

    private static boolean leaving;
    /** Warning still to show on the title screen; null = none. Cleared once the player clicks it away. */
    private static Component pendingWarning;

    static boolean isLeaving() { return leaving; }

    static void leave(Minecraft mc, float health) {
        if (leaving) return;
        leaving = true;
        String hp = String.format(java.util.Locale.ROOT, "%.1f", health / 2f);
        Component msg = Component.literal("[Macro Recorder] Left the world: health dropped below 1 heart ("
                + hp + " hearts left). The task was stopped.");
        pendingWarning = msg;
        SafetyMonitorImpl.LOG.warn("Leaving the world: health {} HP", health);
        if (Services.executor != null && Services.executor.isRunning())
            Services.executor.stop(mc, "Left the world: below 1 heart");
        if (MacroServices.playback.isPlaying()) MacroServices.playback.stop(mc);
        mc.options.keyUse.setDown(false);
        mc.options.keyAttack.setDown(false);
        ClientPacketListener c = mc.getConnection();
        if (c != null) c.getConnection().disconnect(msg);
    }

    /** Called from the tick when there is no player any more. */
    static void onNoPlayer() { leaving = false; }

    /** ScreenEvents.AFTER_INIT hook. */
    static void onScreenInit(Minecraft mc, Screen screen) {
        if (pendingWarning == null) return;
        if (screen instanceof DisconnectedScreen) {
            pendingWarning = null; // vanilla is showing our reason already
        } else if (screen instanceof TitleScreen) {
            Component msg = pendingWarning;
            mc.execute(() -> mc.gui.setScreen(new AlertScreen(() -> {
                pendingWarning = null;
                mc.gui.setScreen(new TitleScreen());
            }, Component.literal("Macro Recorder: low health"), msg)));
        }
    }
}
