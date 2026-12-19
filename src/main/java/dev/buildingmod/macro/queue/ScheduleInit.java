package dev.buildingmod.macro.queue;

import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * X9: runs the queue at the time chosen on the "⏰ Start later" screen. Saved in
 * config/macrorecorder/queue_schedule.json so it survives restarts. Checked once a second; never
 * interrupts something that is already running (it waits for it, up to {@link QueueSchedule#LATE}).
 */
public final class ScheduleInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private static QueueSchedule schedule = new QueueSchedule();
    private static Path file;
    private static long lastCheck;
    /** A message that could not be shown yet (not in a world); shown on the next tick in a world. */
    private static String pending;
    /** True while the start waits because something else runs (in a world): the reason if it is then missed. */
    private static boolean waitedBusy;

    private ScheduleInit() {}

    public static QueueSchedule schedule() {
        return schedule;
    }

    static void init() {
        file = FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("queue_schedule.json");
        try {
            if (Files.exists(file)) schedule = QueueSchedule.decode(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOG.warn("Could not read queue_schedule.json; the scheduled start is off", e);
        }
        V4Services.toolButtons.add(new ToolButton("queue-schedule", "⏰ Start queue later",
                "Pick a time (like 21:00) and the task queue starts by itself, once or every day.",
                ScheduleScreen::new));
        SafeTick.end("queue", ScheduleInit::tick);
    }

    /** Called by the screen after a change. */
    static void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "queue_schedule", ".tmp");
            Files.writeString(tmp, schedule.encode(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOG.error("Could not save the queue schedule", e);
        }
    }

    private static boolean busy(Minecraft mc) {
        if (mc.player == null || mc.level == null) return true; // not in a world: can't start yet
        Executor ex = Services.executor;
        if (ex != null && ex.isRunning()) return true;
        if (MacroServices.playback != null && MacroServices.playback.isPlaying()) return true;
        return MacroServices.capture != null && MacroServices.capture.isRecording();
    }

    private static int waiting() {
        FileTaskQueue q = QueueInit.queue();
        return q == null ? 0 : q.size();
    }

    private static void tick(Minecraft mc) {
        if (pending != null && mc.player != null) {
            say(mc, pending);
            pending = null;
        }
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastCheck < 1000) return;
        lastCheck = nowMs;
        LocalDateTime now = LocalDateTime.now();
        String at = schedule.next() == null ? "" : String.format("%02d:%02d", schedule.time().getHour(),
                schedule.time().getMinute());
        switch (schedule.check(now, busy(mc))) {
            case WARN -> say(mc, waiting() == 0
                    ? "⏰ The queue should start in 1 minute, but it is empty! Press "
                            + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.open_queue") + " to add recordings."
                    : "⏰ The queue starts in 1 minute (" + waiting() + " waiting). Go where it should start.");
            case WAIT -> waitedBusy = mc.player != null && mc.level != null;
            case START -> {
                waitedBusy = false;
                save();
                start(mc, at);
            }
            case MISSED -> {
                save();
                String why = waitedBusy
                        ? "something else was still running for more than 30 minutes"
                        : "the game was closed or you were not in a world";
                waitedBusy = false;
                String msg = "⏰ The queue did not start at " + at + " because " + why + "." + (schedule.enabled() ? " Next try: " + QueueSchedule.when(schedule.next(),
                        now.toLocalDate()) + "." : "");
                if (mc.player != null) say(mc, msg);
                else pending = msg;
            }
            default -> {
            }
        }
    }

    private static void start(Minecraft mc, String at) {
        FileTaskQueue q = QueueInit.queue();
        Executor ex = Services.executor;
        String again = schedule.enabled() ? " Next time: " + QueueSchedule.when(schedule.next(),
                LocalDateTime.now().toLocalDate()) + "." : "";
        if (q == null || ex == null) {
            say(mc, "⏰ It is " + at + " but the queue can't start: part of the mod did not load. Restart the game.");
            return;
        }
        MacroProgram next = q.poll();
        if (next == null) {
            say(mc, "⏰ It is " + at + " but the queue is empty, so nothing started." + again);
            return;
        }
        if (mc.gui.screen() != null) mc.gui.setScreen(null);
        say(mc, "⏰ It is " + at + ": starting the queue with \"" + next.name() + "\"." + again);
        LOG.info("Scheduled queue start: '{}'", next.name());
        ex.start(mc, next);
    }

    /** One line for the status badge while nothing runs, e.g. "Queue at 21:00 (in 1:18)"; null when off. */
    public static String badgeText() {
        LocalDateTime n = schedule.next();
        if (n == null) return null;
        String hm = String.format("%02d:%02d", n.getHour(), n.getMinute());
        Duration left = Duration.between(LocalDateTime.now(), n);
        if (left.isNegative()) return "Queue starting…";
        if (left.toHours() >= 24) return "Queue " + QueueSchedule.when(n, LocalDateTime.now().toLocalDate());
        return "Queue at " + hm + " (in " + QueueSchedule.countdown(left) + ")" + (waiting() == 0 ? " EMPTY!" : "");
    }

    private static void say(Minecraft mc, String text) {
        if (mc.player == null) return;
        mc.player.sendSystemMessage(Component.literal("[Macro] " + text));
        dev.buildingmod.macro.ui.Notice.remember(text); // the in-game tests read what the player was told
    }
}
