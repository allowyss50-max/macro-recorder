package dev.buildingmod.macro.ui;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Every short message of the mod ("✔ Saved", "■ Stopped", the wand help…) shows here: a small
 * rounded card above the hotbar with a coloured edge and icon, instead of the vanilla action bar
 * (servers use that bar a lot, so the two never fight any more). Messages also go to a short
 * history that the in-game tests read.
 */
public final class Notice {
    private static final int DEFAULT_TICKS = 60;
    private static final int FADE_TICKS = 8;
    private static final int MAX_HISTORY = 80;

    private static String text = "";
    private static int left;
    private static int total;
    private static final Deque<String> HISTORY = new ArrayDeque<>();

    private Notice() {}

    public static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath("macrorecorder", "notice"), Notice::extract);
        dev.buildingmod.macro.SafeTick.end("ui", mc -> {
            if (left > 0) left--;
        });
    }

    /** Shows a message for 3 seconds. */
    public static void show(String message) {
        show(message, DEFAULT_TICKS);
    }

    /** Shows a message for the given ticks. The same text again only keeps it up (no flicker). */
    public static synchronized void show(String message, int ticks) {
        String m = clean(message);
        if (m.isEmpty()) {
            left = 0;
            return;
        }
        boolean same = m.equals(text) && left > 0;
        if (!same) remember(m);
        text = m;
        left = Math.max(same ? left : 0, ticks);
        total = Math.max(left, 1);
    }

    /** Hides the current message if it is this one (or any message when text is null). */
    public static synchronized void hide(String message) {
        if (message == null || clean(message).equals(text)) left = 0;
    }

    /** Also used for chat lines, so tests see everything the player was told. */
    public static synchronized void remember(String message) {
        String m = clean(message);
        if (m.isEmpty()) return;
        HISTORY.addLast(m);
        while (HISTORY.size() > MAX_HISTORY) HISTORY.removeFirst();
    }

    /** Recent messages, oldest first. */
    public static synchronized List<String> history() {
        return new ArrayList<>(HISTORY);
    }

    public static synchronized void clearHistory() {
        HISTORY.clear();
    }

    /** The message on screen now, or "" when none. */
    public static synchronized String current() {
        return left > 0 ? text : "";
    }

    /** Removes "[Macro] " and colour codes. */
    static String clean(String s) {
        if (s == null) return "";
        String t = s.replaceAll("§.", "").trim();
        if (t.startsWith("[Macro]")) t = t.substring(7).trim();
        return t;
    }

    /** The colour that fits the message: red for problems, green for good news, gold for waiting. */
    static int colorOf(String s) {
        if (s.isEmpty()) return Ui.AQUA;
        char c = s.charAt(0);
        if (c == '⚠' || c == '■' || c == '✖' || c == '●') return Ui.RED;
        if (c == '✔' || c == '▶' || c == '★') return Ui.GREEN;
        if (c == '⏸' || c == '⌛' || c == '↻' || c == '⌂') return Ui.GOLD;
        String low = s.toLowerCase();
        if (low.startsWith("could not") || low.startsWith("can't") || low.contains("first") && low.contains("stop"))
            return Ui.RED;
        return Ui.AQUA;
    }

    private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        String t;
        int l, tot;
        synchronized (Notice.class) {
            t = text;
            l = left;
            tot = total;
        }
        if (l <= 0 || t.isEmpty() || mc.player == null) return;
        Font font = mc.font;
        int sw = g.guiWidth(), sh = g.guiHeight();
        int maxW = Math.min(300, sw - 24);
        List<FormattedCharSequence> lines = font.split(Component.literal(t), maxW);
        if (lines.size() > 3) lines = lines.subList(0, 3);
        int w = 0;
        for (FormattedCharSequence line : lines) w = Math.max(w, font.width(line));
        int h = lines.size() * 10 + 6;
        int cardW = w + 14;
        int x = sw / 2 - cardW / 2;
        // Bottom edge sits where the vanilla action bar would be, above hearts and armour.
        int y = sh - 62 - h;
        float alpha = l >= FADE_TICKS ? 1f : l / (float) FADE_TICKS;
        if (tot - l < 3) alpha = Math.min(alpha, (tot - l + 1) / 3f);
        int color = colorOf(t);
        Ui.card(g, x, y, cardW, h, Ui.withAlpha(0xE0101018, alpha), Ui.withAlpha(color, alpha * 0.9f));
        g.fill(x + 1, y + 2, x + 3, y + h - 2, Ui.withAlpha(color, alpha));
        int a = Math.max(5, Math.round(alpha * 255));
        for (int i = 0; i < lines.size(); i++) {
            g.centeredText(font, lines.get(i), sw / 2 + 1, y + 4 + i * 10, (a << 24) | 0xFFFFFF);
        }
    }
}
