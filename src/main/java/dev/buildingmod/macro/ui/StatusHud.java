package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Playback;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.config.SetupRecorder;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.exec.Eta;
import dev.buildingmod.macro.playback.PlaybackEngine;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * A small card in the top-left corner so you always know what the mod is doing:
 * a blinking red dot while recording, a green ▶ while playing (with what it is doing, the time
 * left and a progress bar), yellow pause bars when paused, an aqua card when the queue is set to
 * start later. Nothing is drawn when the mod is idle.
 */
public final class StatusHud {
    private StatusHud() {}

    public static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath("macrorecorder", "status_badge"), StatusHud::extract);
    }

    enum Icon { REC, PLAY, PAUSE, CLOCK }

    /** label = big word, right = clock or %, info/detail = optional grey lines, progress -1 = no bar. */
    record Badge(int color, Icon icon, String label, String right, String info, String detail, double progress,
                 boolean blink) {}

    static Badge badge() {
        if (MacroServices.capture != null && MacroServices.capture.isRecording()) {
            return new Badge(Ui.RED, Icon.REC, "REC", clock(MacroServices.capture.ticks()),
                    Ui.key("key.macrorecorder.record") + " = stop", "", -1, true);
        }
        if (SetupRecorder.isActive()) {
            return new Badge(Ui.RED, Icon.REC, "SHOWING", "", "Showing where to get "
                    + Ui.itemName(SetupRecorder.itemId()), "", -1, true);
        }
        Executor ex = Services.executor;
        if (ex != null && ex.isRunning()) {
            double p = ex.progress();
            String info = "", detail = "";
            if (ex instanceof ActionExecutor ae) {
                StringBuilder sb = new StringBuilder();
                if (ae.repetitions() == Integer.MAX_VALUE) sb.append("Round ").append(ae.repetition()).append(" ↻");
                else if (ae.repetitions() > 1) sb.append("Round ").append(ae.repetition()).append(" of ").append(ae.repetitions());
                if (ae.segments() > 1) sb.append(sb.isEmpty() ? "" : " · ").append("Part ").append(ae.segment()).append(" of ").append(ae.segments());
                if (ae.repetitions() != Integer.MAX_VALUE) {
                    long left = Eta.remainingTicks(ae.elapsedTicks(), p);
                    if (left >= 0) sb.append(sb.isEmpty() ? "" : " · ").append(Eta.format(left)).append(" left");
                }
                info = sb.toString();
                detail = ae.activity();
            }
            if (ex.isPaused()) {
                return new Badge(Ui.GOLD, Icon.PAUSE, "PAUSED", Math.round(p * 100) + "%",
                        Ui.key("key.macrorecorder.pause") + " = go on", detail, p, false);
            }
            return new Badge(Ui.GREEN, Icon.PLAY, "PLAYING", Math.round(p * 100) + "%", info, detail, p, false);
        }
        Playback pb = MacroServices.playback;
        if (pb != null && pb.isPlaying()) {
            Recording r = pb instanceof PlaybackEngine e ? e.recording() : null;
            int total = r == null ? 0 : r.ticks();
            double p = total <= 0 ? -1 : Math.min(1, pb.position() / (double) total);
            boolean paused = pb instanceof PlaybackEngine e && e.isPaused();
            String info = pb.isLoop() ? "↻ Loop is on" : "";
            if (paused) return new Badge(Ui.GOLD, Icon.PAUSE, "PAUSED", clock(pb.position()),
                    "Close the screen to go on", "", p, false);
            return new Badge(Ui.GREEN, Icon.PLAY, "PLAYING", clock(pb.position()) + (total > 0 ? " / " + clock(total) : ""),
                    info, "", p, false);
        }
        String timer = dev.buildingmod.macro.queue.ScheduleInit.badgeText(); // X9: scheduled queue start
        if (timer != null) return new Badge(Ui.AQUA, Icon.CLOCK, "WAITING", "", timer, "", -1, false);
        return null;
    }

    private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Badge b;
        try {
            b = badge();
        } catch (RuntimeException e) {
            return; // a module not loaded yet: draw nothing rather than crash the HUD
        }
        if (b == null) return;
        draw(g, mc.font, b, 4, 4);
    }

    static void draw(GuiGraphicsExtractor g, Font font, Badge b, int x, int y) {
        FormattedCharSequence label = Component.literal(b.label()).withStyle(ChatFormatting.BOLD).getVisualOrderText();
        int labelW = font.width(label);
        int rightW = b.right().isEmpty() ? 0 : font.width(b.right()) + 10;
        int w = Math.max(96, 20 + labelW + rightW + 6);
        String info = b.info() == null ? "" : b.info();
        String detail = b.detail() == null ? "" : b.detail();
        int maxLine = 200;
        if (!info.isEmpty()) w = Math.max(w, Math.min(maxLine, font.width(info)) + 12);
        if (!detail.isEmpty()) w = Math.max(w, Math.min(maxLine, font.width(detail)) + 12);
        int h = 16 + (info.isEmpty() ? 0 : 10) + (detail.isEmpty() ? 0 : 10) + (b.progress() >= 0 ? 5 : 0)
                + (info.isEmpty() && detail.isEmpty() ? 0 : 2);

        Ui.card(g, x, y, w, h, 0xD8101018, Ui.withAlpha(b.color(), 0.55f));
        g.fill(x + 1, y + 2, x + 3, y + h - 2, b.color());

        boolean on = !b.blink() || (System.currentTimeMillis() / 500) % 2 == 0;
        int ix = x + 8, iy = y + 4;
        if (on) icon(g, b.icon(), ix, iy, b.color());
        if (!on && b.icon() == Icon.REC) icon(g, b.icon(), ix, iy, Ui.withAlpha(b.color(), 0.35f));
        g.centeredText(font, label, x + 20 + labelW / 2, y + 4, b.color());
        if (!b.right().isEmpty()) g.text(font, b.right(), x + w - 6 - font.width(b.right()), y + 4, Ui.WHITE);

        int ty = y + 16;
        if (!info.isEmpty()) {
            g.text(font, Ui.fit(font, info, w - 12), x + 7, ty, Ui.GREY);
            ty += 10;
        }
        if (!detail.isEmpty()) {
            g.text(font, Ui.fit(font, detail, w - 12), x + 7, ty, Ui.WHITE);
            ty += 10;
        }
        if (b.progress() >= 0) {
            int bx = x + 7, bw = w - 14, by = y + h - 6;
            g.fill(bx, by, bx + bw, by + 3, 0x50FFFFFF);
            int fw = (int) Math.round(bw * Math.max(0, Math.min(1, b.progress())));
            if (fw > 0) g.fill(bx, by, bx + fw, by + 3, b.color());
        }
    }

    /** 8x8 icons drawn with pixels, so they look the same with every font and resource pack. */
    private static void icon(GuiGraphicsExtractor g, Icon icon, int x, int y, int color) {
        switch (icon) {
            case REC -> {
                g.fill(x + 2, y, x + 6, y + 8, color);
                g.fill(x + 1, y + 1, x + 7, y + 7, color);
                g.fill(x, y + 2, x + 8, y + 6, color);
            }
            case PLAY -> {
                for (int i = 0; i < 4; i++) g.fill(x + 1 + i * 2, y + i, x + 3 + i * 2, y + 8 - i, color);
            }
            case PAUSE -> {
                g.fill(x + 1, y, x + 3, y + 8, color);
                g.fill(x + 5, y, x + 7, y + 8, color);
            }
            case CLOCK -> {
                g.fill(x + 2, y, x + 6, y + 1, color);
                g.fill(x + 2, y + 7, x + 6, y + 8, color);
                g.fill(x, y + 2, x + 1, y + 6, color);
                g.fill(x + 7, y + 2, x + 8, y + 6, color);
                g.fill(x + 1, y + 1, x + 2, y + 2, color);
                g.fill(x + 6, y + 1, x + 7, y + 2, color);
                g.fill(x + 1, y + 6, x + 2, y + 7, color);
                g.fill(x + 6, y + 6, x + 7, y + 7, color);
                g.fill(x + 4, y + 2, x + 5, y + 5, color);
                g.fill(x + 4, y + 4, x + 6, y + 5, color);
            }
        }
    }

    /** 75 ticks -> "0:03". */
    static String clock(int ticks) {
        int s = Math.max(0, ticks / 20);
        return s / 60 + ":" + String.format("%02d", s % 60);
    }
}
