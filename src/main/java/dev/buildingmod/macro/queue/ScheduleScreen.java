package dev.buildingmod.macro.queue;

import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * X9: "⏰ Start the queue later". Pick hour and minute with big +/- buttons, choose Once or Every day,
 * then Turn on. Shows the clock now and when the queue will start. Works with a null parent.
 */
public class ScheduleScreen extends Screen {
    private final Screen parent;
    private int hour;
    private int minute;
    private boolean daily;

    public ScheduleScreen(Screen parent) {
        super(Component.literal("Start the queue later"));
        this.parent = parent;
        QueueSchedule s = ScheduleInit.schedule();
        LocalTime t = s.enabled() ? s.time() : LocalTime.now().plusMinutes(65).withMinute(0);
        hour = t.getHour();
        minute = t.getMinute();
        daily = s.enabled() && s.daily();
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int y = Ui.HEADER + 42;
        // Hours (left of the big clock) and minutes (right of it).
        addRenderableWidget(Ui.button("▲", cx - 70, y - 22, 30, "One hour later.", b -> addMinutes(60)));
        addRenderableWidget(Ui.button("▼", cx - 70, y + 22, 30, "One hour earlier.", b -> addMinutes(-60)));
        addRenderableWidget(Ui.button("▲", cx + 40, y - 22, 30, "5 minutes later.", b -> addMinutes(5)));
        addRenderableWidget(Ui.button("▼", cx + 40, y + 22, 30, "5 minutes earlier.", b -> addMinutes(-5)));
        addRenderableWidget(Ui.button("+1", cx + 74, y - 22, 24, "1 minute later.", b -> addMinutes(1)));
        addRenderableWidget(Ui.button("-1", cx + 74, y + 22, 24, "1 minute earlier.", b -> addMinutes(-1)));

        int ry = y + 48;
        addRenderableWidget(Ui.button(daily ? "↻ Every day" : "1× Only once", cx - 60, ry, 120,
                daily ? "Now: it starts at this time EVERY day. Click to make it only once."
                        : "Now: it starts only ONE time. Click to make it every day.", b -> {
                    daily = !daily;
                    rebuildWidgets();
                }));

        int by = Ui.footerY(height);
        QueueSchedule s = ScheduleInit.schedule();
        Ui.Cols fc = Ui.cols(width, 3, 120);
        addRenderableWidget(Ui.button("✔ Turn on", fc.x(0), by, fc.w(),
                "Save this time. The queue starts by itself then (the game must be open and you in a world).",
                b -> turnOn()));
        var off = addRenderableWidget(Ui.button("✖ Turn off", fc.x(1), by, fc.w(),
                "Cancel the timer. Nothing will start by itself.", b -> {
                    ScheduleInit.schedule().off();
                    ScheduleInit.save();
                    rebuildWidgets();
                }));
        off.active = s.enabled();
        addRenderableWidget(Ui.button("Back", fc.x(2), by, fc.w(), "Go back. A timer that is on stays on.",
                b -> onClose()));
    }

    private void addMinutes(int delta) {
        int total = Math.floorMod(hour * 60 + minute + delta, 24 * 60);
        hour = total / 60;
        minute = total % 60;
    }

    private void turnOn() {
        ScheduleInit.schedule().set(LocalTime.of(hour, minute), daily, LocalDateTime.now());
        ScheduleInit.save();
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int cx = width / 2;
        int y = Ui.HEADER + 44;
        Ui.panel(g, cx - 36, y - 4, cx + 36, y + 18);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        LocalDateTime now = LocalDateTime.now();
        Ui.title(g, font, width, "⏰", "Start the queue later",
                "Like an alarm clock: the queue starts by itself.");
        g.centeredText(font, String.format("Now it is %02d:%02d", now.getHour(), now.getMinute()), cx,
                Ui.HEADER + 8, Ui.GREY);
        int y = Ui.HEADER + 42;
        // the big alarm clock
        Ui.card(g, cx - 36, y - 1, 72, 22, 0xE0141822, Ui.withAlpha(Ui.GOLD, 0.8f));
        g.pose().pushMatrix();
        g.pose().translate(cx, y + 3);
        g.pose().scale(2f, 2f);
        g.centeredText(font, String.format("%02d:%02d", hour, minute), 0, 0, Ui.GOLD);
        g.pose().popMatrix();
        g.centeredText(font, "hour", cx - 55, y + 6, Ui.DIM);
        g.centeredText(font, "min", cx + 55, y + 6, Ui.DIM);

        QueueSchedule s = ScheduleInit.schedule();
        FileTaskQueue q = QueueInit.queue();
        int waiting = q == null ? 0 : q.size();
        int sy = y + 74;
        if (s.next() != null) {
            String line = "ON: the queue starts " + QueueSchedule.when(s.next(), now.toLocalDate())
                    + " (in " + QueueSchedule.in(Duration.between(now, s.next())) + ")"
                    + (s.daily() ? ", and again every day." : ".");
            g.centeredText(font, Ui.fit(font, line, width - 16), cx, sy, Ui.GREEN);
            boolean changed = s.time().getHour() != hour || s.time().getMinute() != minute || s.daily() != daily;
            if (changed) g.centeredText(font, "You changed the time: click \"Turn on\" to save it.", cx, sy + 12, Ui.GOLD);
        } else {
            g.centeredText(font, Ui.fit(font, "OFF: nothing starts by itself. Pick a time, then \"Turn on\".", width - 16),
                    cx, sy, Ui.GREY);
        }
        if (waiting == 0) {
            Ui.message(g, font, "The queue is empty! Add recordings to it first (press "
                    + Ui.key("key.macrorecorder.open_queue") + ").", Ui.RED, cx, sy + 24, width - 20);
        } else {
            g.centeredText(font, waiting + (waiting == 1 ? " recording is" : " recordings are")
                    + " waiting in the queue.", cx, sy + 24, Ui.WHITE);
        }
        g.centeredText(font, Ui.fit(font, "Keep the game open. Over 30 min late = skipped.", width - 16),
                cx, Math.min(sy + 38, height - Ui.FOOTER - 12), Ui.DIM);
    }
}
