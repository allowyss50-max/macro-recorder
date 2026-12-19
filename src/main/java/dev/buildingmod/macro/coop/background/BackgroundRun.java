package dev.buildingmod.macro.coop.background;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a macro running at full speed in a window that is NOT the focused one. Needed for co-op with several game
 * windows on one computer (only one window can have focus), and just as useful with one window when the player
 * looks at something else while it builds.
 *
 * <p>While a recording plays or the executor runs:
 * <ul>
 *   <li><b>No pause menu on focus loss.</b> Vanilla opens the pause menu half a second after the window loses focus
 *       ("pauseOnLostFocus"); every run waits while a menu is open, so the unfocused windows stood still. The option
 *       is switched off for the run and put back as it was afterwards (also when the game closes).</li>
 *   <li><b>No "AFK" frame limit.</b> Vanilla drops to 30 fps after a minute without real keyboard/mouse input and to
 *       10 fps after ten minutes. A macro is input the game does not count, so long runs and every window without
 *       focus got choppy. Each tick of a run counts as input.</li>
 *   <li><b>No App Nap on macOS.</b> macOS throttles the timers of apps whose windows are hidden behind others;
 *       see {@link MacAppNap}.</li>
 * </ul>
 * Pure decision logic is in {@link Hold} (unit tested); this class only touches the game.
 */
public final class BackgroundRun {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/background");
    private static final Hold HOLD = new Hold();
    private static boolean fpsWarned;

    private BackgroundRun() {}

    public static void init() {
        dev.buildingmod.macro.SafeTick.end("background", BackgroundRun::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> release(mc));
    }

    /** True while a recording plays or the executor runs a program (paused by the player included). */
    public static boolean macroRunning() {
        try {
            if (MacroServices.playback != null && MacroServices.playback.isPlaying()) return true;
            return Services.executor != null && Services.executor.isRunning();
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void tick(Minecraft mc) {
        if (mc.options == null) return;
        switch (HOLD.update(macroRunning(), mc.options.pauseOnLostFocus)) {
            case BEGIN -> {
                mc.options.pauseOnLostFocus = false;
                MacAppNap.begin();
            }
            case END -> {
                mc.options.pauseOnLostFocus = HOLD.saved();
                MacAppNap.end();
            }
            case KEEP -> mc.options.pauseOnLostFocus = false;   // F3+P during a run would turn it back on
            case IDLE -> { return; }
        }
        closeFocusPause(mc);
        if (HOLD.holding()) keepFramerate(mc);
    }

    /**
     * A window that lost focus before the run started already shows the pause menu (co-op: windows 2 and 3 when
     * the leader presses play). Every run waits while a menu is open, so close it in windows without focus only;
     * in the focused window the player opened it on purpose.
     */
    public static void closeFocusPause(Minecraft mc) {
        try {
            if (!mc.isWindowActive()
                    && mc.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
                mc.gui.setScreen(null);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("Could not close the pause menu of a background window", e);
        }
    }

    private static void keepFramerate(Minecraft mc) {
        try {
            mc.getFramerateLimitTracker().onInputReceived();
        } catch (RuntimeException | LinkageError e) {
            if (!fpsWarned) {
                fpsWarned = true;
                LOG.warn("Could not keep the frame rate up while a macro runs", e);
            }
        }
    }

    /** Puts the player's option back (game closing, or co-op switched off mid-run). */
    static void release(Minecraft mc) {
        if (!HOLD.holding()) return;
        if (mc.options != null) mc.options.pauseOnLostFocus = HOLD.saved();
        HOLD.reset();
        MacAppNap.end();
    }

    /** State machine: remembers the player's own pauseOnLostFocus while a run holds it off. */
    static final class Hold {
        enum Step { IDLE, BEGIN, KEEP, END }

        private boolean holding;
        private boolean saved;

        Step update(boolean running, boolean currentPauseOnLostFocus) {
            if (running && !holding) {
                holding = true;
                saved = currentPauseOnLostFocus;
                return Step.BEGIN;
            }
            if (running) return Step.KEEP;
            if (holding) {
                holding = false;
                return Step.END;
            }
            return Step.IDLE;
        }

        boolean holding() { return holding; }
        boolean saved() { return saved; }
        void reset() { holding = false; }
    }
}
