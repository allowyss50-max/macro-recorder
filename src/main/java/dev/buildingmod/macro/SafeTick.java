package dev.buildingmod.macro;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tick handlers of every module go through here. An exception thrown from a Fabric tick event
 * crashes the whole game, so a bug in one module would close Minecraft in the middle of a build.
 * Instead: log it (first time with the stack trace, then rarely), stop whatever the mod is running
 * so the player gets the controls back, and say so once in chat.
 */
public final class SafeTick {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final Map<String, Integer> FAILURES = new ConcurrentHashMap<>();

    private SafeTick() {}

    public static void end(String module, ClientTickEvents.EndTick handler) {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> run(module, mc, () -> handler.onEndTick(mc)));
    }

    public static void start(String module, ClientTickEvents.StartTick handler) {
        ClientTickEvents.START_CLIENT_TICK.register(mc -> run(module, mc, () -> handler.onStartTick(mc)));
    }

    /** Runs one piece of tick work; never lets an exception reach the game loop. */
    public static void run(String module, Minecraft mc, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException | LinkageError e) {
            failed(module, mc, e);
        }
    }

    /** How often a module's tick failed (for tests and the log). */
    public static int failures(String module) {
        return FAILURES.getOrDefault(module, 0);
    }

    private static void failed(String module, Minecraft mc, Throwable e) {
        int n = FAILURES.merge(module, 1, Integer::sum);
        if (n == 1) {
            LOG.error("Macro Recorder: error in the {} module (the game keeps running)", module, e);
        } else if (n % 1000 == 0) {
            LOG.error("Macro Recorder: {} errors so far in the {} module, latest: {}", n, module, e.toString());
        }
        try {
            if (Services.executor != null && Services.executor.isRunning()) {
                Services.executor.stop(mc, "Internal error in the " + module + " module (see latest.log)");
            }
            if (MacroServices.playback.isPlaying()) MacroServices.playback.stop(mc);
            if (n == 1 && mc.player != null) {
                mc.player.sendSystemMessage(Component.literal(
                        "[Macro] Something went wrong in the " + module + " module. Your game is fine; "
                                + "the macro was stopped. Details are in logs/latest.log."));
            }
        } catch (RuntimeException | LinkageError again) {
            LOG.debug("Could not stop after an error", again);
        }
    }
}
