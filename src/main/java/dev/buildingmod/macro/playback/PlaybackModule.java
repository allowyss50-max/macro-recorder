package dev.buildingmod.macro.playback;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Playback;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.api.v3.Coop;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.exec.ActionExecutor;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hotkeys, loading the last recording on startup, and the HUD.
 * F6 record/stop, F7 play/stop, F8 loop on/off, F9 stop everything, F10 pause/resume
 * (all rebindable in Controls).
 *
 * v2: when the action extractor and executor modules are present, F7 runs the selected program
 * (or the last recording turned into a program) through the executor, which can run anywhere,
 * rotated, repeated, with resupply/safety/combat. Without them, or when the recording has no
 * understood actions, F7 falls back to the v1 raw replay.
 */
public final class PlaybackModule {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final double WARN_DISTANCE = 2.0;

    private static KeyMapping recordKey;
    private static KeyMapping playKey;
    private static KeyMapping loopKey;
    private static KeyMapping stopKey;
    private static KeyMapping pauseKey;

    /** The recording F7 plays: the last one saved, or the latest on disk at startup. */
    private static Recording last;
    /** Executor state last tick, to announce when it stops on its own. */
    private static boolean executorWasRunning;
    /** ActionExecutor.programsStarted() last seen, to spot tasks started from the queue. */
    private static int seenStarts;

    private PlaybackModule() {}

    public static void init() {
        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "main"));
        recordKey = register("key.macrorecorder.record", InputConstants.UNKNOWN.getValue(), category);
        playKey = register("key.macrorecorder.play", InputConstants.UNKNOWN.getValue(), category);
        loopKey = register("key.macrorecorder.loop", InputConstants.UNKNOWN.getValue(), category);
        stopKey = register("key.macrorecorder.stop", InputConstants.UNKNOWN.getValue(), category);
        pauseKey = register("key.macrorecorder.pause", InputConstants.UNKNOWN.getValue(), category);

        try {
            last = MacroServices.store.loadLatest().orElse(null);
            if (last != null) LOG.info("Loaded recording '{}' ({} ticks)", last.name(), last.ticks());
        } catch (Exception e) {
            LOG.warn("Could not load the latest recording", e);
        }

        dev.buildingmod.macro.SafeTick.end("playback", PlaybackModule::onEndTick);
    }

    private static KeyMapping register(String name, int key, KeyMapping.Category category) {
        return KeyMappingHelper.registerKeyMapping(
                new KeyMapping(name, InputConstants.Type.KEYBOARD, key, category));
    }

    private static void onEndTick(Minecraft mc) {
        Executor exec = Services.executor;
        if (mc.player == null) {
            // Left the world: stop everything, keep what was recorded.
            if (MacroServices.capture.isRecording()) finishRecording(mc);
            if (MacroServices.playback.isPlaying()) MacroServices.playback.stop(mc);
            // The executor stops itself after a short grace, or stays paused while auto-reconnect recovers.
            return;
        }
        while (recordKey.consumeClick()) onRecordKey(mc);
        while (playKey.consumeClick()) onPlayKey(mc);
        while (loopKey.consumeClick()) onLoopKey(mc);
        while (stopKey.consumeClick()) onStopKey(mc);
        while (pauseKey.consumeClick()) onPauseKey(mc);
        announceExecutorEnd(mc);
        MacroHud.tick(mc, last);
    }

    private static boolean busy() {
        Executor exec = Services.executor;
        return MacroServices.playback.isPlaying() || (exec != null && exec.isRunning());
    }

    private static void onRecordKey(Minecraft mc) {
        if (MacroServices.capture.isRecording()) {
            finishRecording(mc);
        } else if (busy()) {
            MacroHud.flash(mc, "It's still playing. Stop it first with " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.stop") + ".");
        } else {
            MacroServices.capture.start(mc);
            MacroHud.flash(mc, "● Recording! Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.record") + " again to stop.");
        }
    }

    private static void onPlayKey(Minecraft mc) {
        Playback playback = MacroServices.playback;
        Executor exec = Services.executor;
        if (MacroServices.capture.isRecording()) {
            MacroHud.flash(mc, "You are recording. Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.record") + " to stop recording first.");
        } else if (exec != null && exec.isRunning()) {
            exec.stop(mc, "Stopped by you");
            stopCoopRun();
            executorWasRunning = false;
            MacroHud.flash(mc, "■ Stopped.");
        } else if (playback.isPlaying()) {
            playback.stop(mc);
            MacroHud.flash(mc, "■ Playback stopped.");
        } else {
            Coop coop = V3Services.coop;
            boolean coopOn = exec != null && coop != null && coop.isActive();
            // Checked before currentProgram(), which may take a task off the queue.
            if (coopOn && !coop.isLeader()) {
                MacroHud.flash(mc, "Co-op: only the leader"
                        + (coop.members().isEmpty() ? "" : " (" + coop.members().get(0) + ")") + " can start.");
                return;
            }
            MacroProgram program = currentProgram();
            if (exec != null && program != null && program.segments() != null && !program.segments().isEmpty()) {
                if (exec instanceof ActionExecutor ae) ae.setLoop(playback.isLoop());
                exec.start(mc, program);
                // Members start on the leader's "start" (CoopService); the leader is already running.
                if (coopOn && exec.isRunning()) coop.startShared(program);
                if (exec.isRunning()) {
                    executorWasRunning = true;
                    if (exec instanceof ActionExecutor ae) seenStarts = ae.programsStarted();
                    int reps = exec instanceof ActionExecutor ae ? ae.repetitions() : 1;
                    String msg = "▶ Running " + program.name()
                            + (reps == Integer.MAX_VALUE ? " until stopped" : reps > 1 ? " ×" + reps : "")
                            + (coopOn ? " with " + coop.members().size() + " accounts" : "")
                            + ". " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.pause") + " = pause, " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.stop") + " = stop.";
                    announceStart(mc, msg);
                    return;
                }
                MacroHud.flash(mc, exec.lastStopReason());
                return;
            }
            playRaw(mc);
        }
    }

    /** v1 raw replay of the last recording (same coordinates only). */
    private static void playRaw(Minecraft mc) {
        Playback playback = MacroServices.playback;
        if (last == null || last.isEmpty()) {
            MacroHud.flash(mc, "Nothing to play yet. Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.record") + " to record something first.");
            return;
        }
        playback.start(mc, last, playback.isLoop());
        String msg = "▶ Playing " + MacroHud.seconds(last.ticks()) + (playback.isLoop() ? " in a loop" : "");
        double d = distanceToStart(mc.player, last);
        if (d > WARN_DISTANCE) {
            msg += String.format(" ⚠ You are %.0f blocks from where you started recording", d);
        }
        MacroHud.flash(mc, msg);
    }

    /** The program chosen in the UI/library, else the next queued task, else the last recording converted by the extractor. */
    private static MacroProgram currentProgram() {
        MacroProgram selected = Services.selected;
        if (selected != null) return selected;
        if (V3Services.queue != null) {
            try {
                MacroProgram queued = V3Services.queue.poll();
                if (queued != null) return queued;
            } catch (RuntimeException e) {
                LOG.warn("Task queue failed", e);
            }
        }
        if (Services.extractor == null || last == null || last.isEmpty()) return null;
        try {
            MacroProgram p = Services.extractor.programFor(last);
            Services.selected = p;
            return p;
        } catch (RuntimeException e) {
            LOG.warn("Could not turn the recording into actions; using raw replay", e);
            return null;
        }
    }

    private static void onLoopKey(Minecraft mc) {
        Playback playback = MacroServices.playback;
        playback.setLoop(!playback.isLoop());
        if (Services.executor instanceof ActionExecutor ae) ae.setLoop(playback.isLoop());
        MacroHud.flash(mc, playback.isLoop() ? "↻ Loop ON: it repeats until you stop it." : "Loop OFF: it plays once.");
    }

    private static void onPauseKey(Minecraft mc) {
        Executor exec = Services.executor;
        if (exec == null || !exec.isRunning()) {
            MacroHud.flash(mc, "Nothing is playing, so there is nothing to pause.");
        } else if (exec.isPaused()) {
            exec.resume();
            MacroHud.flash(mc, "▶ Resumed.");
        } else {
            exec.pause();
            MacroHud.flash(mc, "⏸ Paused. Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.pause") + " to go on.");
        }
    }

    private static void onStopKey(Minecraft mc) {
        boolean any = false;
        if (MacroServices.capture.isRecording()) {
            finishRecording(mc);
            any = true;
        }
        if (MacroServices.playback.isPlaying()) {
            MacroServices.playback.stop(mc);
            any = true;
        }
        Executor exec = Services.executor;
        if (exec != null && exec.isRunning()) {
            exec.stop(mc, "Stopped by you");
            stopCoopRun();
            executorWasRunning = false;
            any = true;
        }
        MacroHud.flash(mc, any ? "■ Stopped." : "Nothing is running.");
    }

    /** Leader stopping a co-op run stops every member too. */
    private static void stopCoopRun() {
        Coop coop = V3Services.coop;
        try {
            if (coop != null && coop.isActive() && coop.isLeader()) {
                dev.buildingmod.macro.coop.plan.CoopService.INSTANCE.stopShared();
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not stop the co-op run", e);
        }
    }

    /** Start message plus the dry-run warning (missing materials) in chat, which stays readable. */
    private static void announceStart(Minecraft mc, String msg) {
        String warn = Services.executor instanceof ActionExecutor ae ? ae.startWarning() : "";
        if (warn.isEmpty()) {
            MacroHud.flash(mc, msg);
        } else {
            MacroHud.flash(mc, msg + " ⚠ " + warn, 100);
            dev.buildingmod.macro.ui.Notice.remember("⚠ " + warn);
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[Macro] ⚠ " + warn
                    + " (it will fetch more from your item sources, and stops if they run out)"));
        }
    }

    /** When the executor stops by itself: say why (action bar for 6 s and chat), or that it finished. */
    private static void announceExecutorEnd(Minecraft mc) {
        Executor exec = Services.executor;
        boolean running = exec != null && exec.isRunning();
        // A finished task was followed by the next one from the queue.
        if (running && exec instanceof ActionExecutor ae && ae.programsStarted() != seenStarts) {
            seenStarts = ae.programsStarted();
            // A fix pass after the end-of-build check is the same build, not the next task (it says "Fixing them now").
            if (executorWasRunning && ae.fixPass() == 0) announceStart(mc, "✔ Done. ▶ Next in queue: " + ae.programName());
        }
        if (executorWasRunning && !running) {
            String reason = exec.lastStopReason();
            if (reason == null || reason.isEmpty()) {
                MacroHud.flash(mc, "✔ Done.", 100);
            } else {
                String tip = dev.buildingmod.macro.ui.StopHelp.tip(reason, dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.play"));
                MacroHud.flash(mc, "■ Stopped: " + reason, 120);
                dev.buildingmod.macro.ui.Notice.remember("■ Stopped: " + reason);
                mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[Macro] ■ Stopped: " + reason
                        + (tip.isEmpty() ? "" : "\n  → " + tip)));
            }
        }
        executorWasRunning = running;
    }

    /** Stops capture, keeps the result for F7, saves it and turns it into a program (v2). */
    private static void finishRecording(Minecraft mc) {
        Recording rec = MacroServices.capture.stop();
        if (rec == null || rec.isEmpty() || nothingHappened(rec)) {
            MacroHud.flash(mc, "The recording was empty (nothing happened), so nothing was saved.");
            return;
        }
        last = rec;
        String saved;
        try {
            MacroServices.store.save(rec);
            saved = "✔ Saved " + MacroHud.seconds(rec.ticks()) + " of recording. Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.play") + " to play it.";
        } catch (Exception e) {
            LOG.error("Could not save recording", e);
            saved = "⚠ Recorded " + MacroHud.seconds(rec.ticks()) + ", but it could not be saved to a file. " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.play") + " still plays it until you quit.";
        }
        if (Services.extractor != null) {
            try {
                MacroProgram program = Services.extractor.programFor(rec);
                Services.selected = program;
                if (Services.library != null) Services.library.save(program);
            } catch (Exception e) {
                LOG.warn("Could not turn the recording into actions; F7 will use raw replay", e);
                Services.selected = null;
            }
        }
        MacroHud.flash(mc, saved);
    }

    /**
     * True when the player did nothing at all while recording: no key, no click, no turning the
     * camera, no hotbar change and no understood action (GUI clicks, commands). Pressing record twice
     * in a row gives such a recording; it is not worth saving.
     */
    static boolean nothingHappened(Recording rec) {
        java.util.List<dev.buildingmod.macro.api.Frame> frames = rec.frames();
        if (frames.isEmpty()) return true;
        dev.buildingmod.macro.api.Frame first = frames.get(0);
        for (dev.buildingmod.macro.api.Frame f : frames) {
            for (boolean d : f.down()) if (d) return false;
            for (int c : f.clicks()) if (c > 0) return false;
            if (f.hotbarSlot() != first.hotbarSlot()) return false;
            if (Math.abs(f.yaw() - first.yaw()) > 0.5f || Math.abs(f.pitch() - first.pitch()) > 0.5f) return false;
        }
        if (Services.extractor != null) {
            try {
                MacroProgram p = Services.extractor.programFor(rec);
                if (p != null && p.segments() != null) {
                    for (dev.buildingmod.macro.api.action.Segment seg : p.segments()) {
                        for (dev.buildingmod.macro.api.action.MacroAction a : seg.actions()) {
                            if (!(a instanceof dev.buildingmod.macro.api.action.MacroAction.RawInput)
                                    && !(a instanceof dev.buildingmod.macro.api.action.MacroAction.MoveTo)) return false;
                        }
                    }
                }
            } catch (RuntimeException e) {
                return false;
            }
        }
        return true;
    }

    private static double distanceToStart(LocalPlayer p, Recording r) {
        return Math.sqrt(p.distanceToSqr(r.startX(), r.startY(), r.startZ()));
    }
}
