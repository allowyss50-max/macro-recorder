package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Playback;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.exec.Eta;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Status line in the action bar: "● REC 12.3s" or "▶ PLAY 4.0/12.3s (loop)".
 * Refreshed every few ticks so it stays visible; a short message from {@link #flash} wins for 2 s.
 */
final class MacroHud {
    private static final int FLASH_TICKS = 40;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");


    private MacroHud() {}

    static void flash(Minecraft mc, String message) {
        flash(mc, message, FLASH_TICKS);
    }

    /** Short message in the notice card above the hotbar (the status itself is the top-left badge). */
    static void flash(Minecraft mc, String message, int ticks) {
        dev.buildingmod.macro.ui.Notice.show(message, Math.max(ticks, 50));
    }

    static void tick(Minecraft mc, Recording last) {
        // The badge in the top-left corner shows the live status; nothing to refresh here.
    }

    /** The status text, or null when idle. */
    static String status(Recording last) {
        if (MacroServices.capture.isRecording()) {
            return "● REC " + seconds(MacroServices.capture.ticks());
        }
        Executor exec = Services.executor;
        if (exec != null && exec.isRunning()) return executorStatus(exec);
        Playback playback = MacroServices.playback;
        if (playback.isPlaying()) {
            Recording r = playback instanceof PlaybackEngine e && e.recording() != null ? e.recording() : last;
            int total = r == null ? 0 : r.ticks();
            StringBuilder sb = new StringBuilder("▶ PLAY ")
                    .append(String.format("%.1f/%.1fs", playback.position() / 20.0, total / 20.0));
            if (playback.isLoop()) {
                sb.append(" (loop");
                if (playback instanceof PlaybackEngine e && e.loopsDone() > 0) sb.append(" #").append(e.loopsDone() + 1);
                sb.append(')');
            }
            if (playback instanceof PlaybackEngine e && e.isPaused()) sb.append(" paused");
            return sb.toString();
        }
        return null;
    }

    /**
     * "▶ 2/3 ×1/5 [██████░░░░] 58% 1:23 left (≈00:41) Placing cobblestone".
     * Segment and repetition counts are left out when there is only one.
     */
    static String executorStatus(Executor exec) {
        StringBuilder sb = new StringBuilder(exec.isPaused() ? "⏸ " : "▶ ");
        double p = exec.progress();
        if (exec instanceof ActionExecutor ae) {
            if (ae.segments() > 1) sb.append("part ").append(ae.segment()).append('/').append(ae.segments()).append(' ');
            if (ae.repetitions() == Integer.MAX_VALUE) {
                sb.append("round ").append(ae.repetition()).append("/∞ ");
            } else if (ae.repetitions() > 1) {
                sb.append("round ").append(ae.repetition()).append('/').append(ae.repetitions()).append(' ');
            }
        }
        sb.append(Eta.bar(p, 10)).append(' ').append(Math.round(p * 100)).append('%');
        if (exec instanceof ActionExecutor ae) {
            if (ae.repetitions() != Integer.MAX_VALUE) {
                long left = Eta.remainingTicks(ae.elapsedTicks(), p);
                if (left >= 0) {
                    String at = LocalTime.now().plusSeconds(left / 20).format(CLOCK);
                    sb.append(' ').append(Eta.format(left)).append(" left (≈").append(at).append(')');
                }
            }
            String what = ae.activity();
            if (!what.isEmpty()) sb.append(" · ").append(what);
        }
        if (exec.isPaused()) sb.append(" · paused (").append(dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.pause")).append(" to go on)");
        return sb.toString();
    }

    static String seconds(int ticks) {
        return String.format("%.1fs", ticks / 20.0);
    }

}
