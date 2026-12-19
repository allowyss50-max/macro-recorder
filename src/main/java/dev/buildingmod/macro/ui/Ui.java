package dev.buildingmod.macro.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shared look of every Macro Recorder screen: one dark header with an icon and a one-line
 * explanation, one footer bar behind the bottom buttons, striped rows, a message "pill" and
 * tooltips on every button. All screens use these so they look and read the same.
 */
public final class Ui {
    // Text colours (ARGB)
    public static final int WHITE = 0xFFFFFFFF;
    public static final int GREY = 0xFFA8A8B0;
    public static final int DIM = 0xFF70707A;
    public static final int GREEN = 0xFF6BE07A;
    public static final int RED = 0xFFFF6B6B;
    public static final int GOLD = 0xFFFFC84A;
    public static final int AQUA = 0xFF6AD4F0;

    // Panel colours
    private static final int BAR = 0xE8121620;
    private static final int BAR_EDGE = 0xFF2A3140;
    private static final int PANEL = 0xC0161A24;
    private static final int PANEL_EDGE = 0x50FFFFFF;
    private static final int ROW_A = 0x2CFFFFFF;
    private static final int ROW_B = 0x16FFFFFF;
    private static final int ROW_SELECTED = 0x4848C060;

    public static final int ROW = 24;
    /** Height of the header bar; content starts below it. */
    public static final int HEADER = 36;
    /** Height of the footer bar; bottom buttons sit at {@link #footerY(int)}. */
    public static final int FOOTER = 34;

    private Ui() {}

    // ---- widgets ---------------------------------------------------------------------------

    /**
     * A 20 px high button with a tooltip that says in plain words what it does. A label that is too
     * long for the button is cut with "…" (the tooltip still has the whole story).
     */
    public static Button button(String label, int x, int y, int w, String tip, Button.OnPress onPress) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc == null ? null : mc.font;
        String shown = font == null ? label : fit(font, label, w - 6);
        Button.Builder b = Button.builder(Component.literal(shown), onPress).bounds(x, y, w, 20);
        if (tip != null && !tip.isEmpty()) b.tooltip(Tooltip.create(Component.literal(tip)));
        return b.build();
    }

    /** Adds (or replaces) the hover tooltip of any widget. */
    public static <T extends AbstractWidget> T tip(T widget, String tip) {
        if (tip != null && !tip.isEmpty()) widget.setTooltip(Tooltip.create(Component.literal(tip)));
        return widget;
    }

    // ---- layout (every screen must fit a 320 x 240 GUI) -------------------------------------

    /** Width of a centred content column: at most max, and always 8 px away from both edges. */
    public static int contentW(int width, int max) {
        return Math.max(60, Math.min(max, width - 16));
    }

    /** Left x of a centred column of width w. */
    public static int left(int width, int w) {
        return width / 2 - w / 2;
    }

    /** True on small GUIs (big GUI scale or a small window): use short labels and icon buttons. */
    public static boolean narrow(int width) {
        return width < 400;
    }

    /** Equal slots in a row: x(i) is the left edge of slot i, w the width of each slot. */
    public record Cols(int x0, int w, int gap) {
        public int x(int i) {
            return x0 + i * (w + gap);
        }

        /** x just after the last of n slots. */
        public int end(int n) {
            return x0 + n * w + (n - 1) * gap;
        }
    }

    /** n equal slots (each at most maxEach wide) centred on the screen. */
    public static Cols cols(int width, int n, int maxEach) {
        return cols(8, width - 16, n, maxEach, 4);
    }

    /** n equal slots (each at most maxEach wide) centred inside [x, x + areaW). */
    public static Cols cols(int x, int areaW, int n, int maxEach, int gap) {
        int w = Math.max(16, Math.min(maxEach, (areaW - gap * (n - 1)) / Math.max(1, n)));
        int total = n * w + (n - 1) * gap;
        return new Cols(x + areaW / 2 - total / 2, w, gap);
    }

    /**
     * Places buttons right to left inside a list row, so a row never runs off the screen:
     * {@code int x = r.take(50)} gives the x of the next 50 px button; {@link #textW()} is the space
     * left for the row's text.
     */
    public static final class RowLayout {
        private final int left;
        private int right;

        public RowLayout(int left, int right) {
            this.left = left;
            this.right = right;
        }

        /** x of a button of width w, placed left of the ones taken before. */
        public int take(int w) {
            right -= w;
            int x = right;
            right -= 2;
            return x;
        }

        /** Leaves a gap (e.g. between groups of buttons). */
        public void gap(int px) {
            right -= px;
        }

        /** Room left of the buttons for the row's text (from the row's left + 6). */
        public int textW() {
            return Math.max(0, right - left - 10);
        }
    }

    /** Y of the bottom button row. */
    public static int footerY(int height) {
        return height - 27;
    }

    // ---- drawing ---------------------------------------------------------------------------

    /** Header + footer bars. Call from extractBackground, after super. */
    public static void frame(GuiGraphicsExtractor g, int width, int height) {
        g.fill(0, 0, width, HEADER, BAR);
        g.fill(0, HEADER - 1, width, HEADER, BAR_EDGE);
        // a thin gold line that fades out to both sides
        int cx = width / 2;
        for (int i = 0; i < 8; i++) {
            int half = width / 2 * (8 - i) / 8;
            g.fill(cx - half, HEADER, cx + half, HEADER + 1, withAlpha(GOLD, 0.12f + 0.08f * i));
        }
        g.fill(0, height - FOOTER, width, height, BAR);
        g.fill(0, height - FOOTER - 1, width, height - FOOTER, BAR_EDGE);
        // the content sits on one soft dark sheet, so text never fights with the world behind it
        card(g, 4, HEADER + 4, width - 8, height - FOOTER - HEADER - 8, 0x70101018, 0x26FFFFFF);
    }

    /**
     * Friendly "nothing here yet" box in the middle of the content: a big icon, a white line and
     * grey hint lines.
     */
    public static void empty(GuiGraphicsExtractor g, Font font, int width, int y, String icon, String line, String... hints) {
        int w = font.width(line);
        for (String h : hints) w = Math.max(w, font.width(h));
        w = Math.min(w + 24, width - 24);
        int h = 40 + hints.length * 11;
        int x = width / 2 - w / 2;
        card(g, x, y, w, h, 0xC0141822, 0x40FFFFFF);
        g.pose().pushMatrix();
        g.pose().translate(width / 2f, y + 6);
        g.pose().scale(2f, 2f);
        g.centeredText(font, icon, 0, 0, GOLD);
        g.pose().popMatrix();
        g.centeredText(font, fit(font, line, w - 12), width / 2, y + 26, WHITE);
        for (int i = 0; i < hints.length; i++) {
            g.centeredText(font, fit(font, hints[i], w - 12), width / 2, y + 39 + i * 11, GREY);
        }
    }

    /** Icon chip + bold title, and a grey one-line explanation under it. */
    public static void title(GuiGraphicsExtractor g, Font font, int width, String icon, String title, String subtitle) {
        FormattedCharSequence t = Component.literal(title).withStyle(ChatFormatting.BOLD).getVisualOrderText();
        int tw = font.width(t);
        boolean hasIcon = icon != null && !icon.isEmpty();
        int total = tw + (hasIcon ? 18 : 0);
        int x = width / 2 - total / 2;
        if (hasIcon) {
            card(g, x, 3, 14, 14, 0xFF3A2E10, GOLD);
            g.centeredText(font, icon, x + 7, 6, GOLD);
            x += 18;
        }
        g.centeredText(font, t, x + tw / 2, 6, WHITE);
        if (subtitle != null && !subtitle.isEmpty()) {
            g.centeredText(font, fit(font, subtitle, width - 16), width / 2, 22, GREY);
        }
    }

    /** A rounded box: fill colour and a 1 px edge (edge 0 = none). */
    public static void card(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int edge) {
        if (w <= 2 || h <= 2) return;
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        if ((edge >>> 24) != 0) {
            g.fill(x + 1, y, x + w - 1, y + 1, edge);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, edge);
            g.fill(x, y + 1, x + 1, y + h - 1, edge);
            g.fill(x + w - 1, y + 1, x + w, y + h - 1, edge);
        } else {
            g.fill(x + 1, y, x + w - 1, y + 1, fill);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, fill);
            g.fill(x, y + 1, x + 1, y + h - 1, fill);
            g.fill(x + w - 1, y + 1, x + w, y + h - 1, fill);
        }
    }

    /** The colour with its alpha multiplied by a (0..1). */
    public static int withAlpha(int argb, float a) {
        int alpha = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a)));
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    /** A dark rounded box with a thin light edge, e.g. behind a list. */
    public static void panel(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        card(g, x1, y1, x2 - x1, y2 - y1, PANEL, PANEL_EDGE);
    }

    /** Striped list row; selected rows are tinted green with a green edge on the left. */
    public static void row(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int index, boolean selected) {
        card(g, x1, y1, x2 - x1, y2 - y1, selected ? ROW_SELECTED : (index % 2 == 0 ? ROW_A : ROW_B), 0);
        if (selected) g.fill(x1 + 1, y1 + 2, x1 + 3, y2 - 2, GREEN);
    }

    /** Small gold section heading with a line after it. */
    public static void section(GuiGraphicsExtractor g, Font font, String text, int x, int y, int x2) {
        g.text(font, text, x, y, GOLD);
        int lx = x + font.width(text) + 6;
        if (lx < x2) g.fill(lx, y + 4, x2, y + 5, PANEL_EDGE);
    }

    /**
     * A message in a rounded "pill" centred at (cx, y): ✔ green for good news, ⚠ red for problems,
     * grey for info. Long messages wrap onto at most 3 lines (the pill grows upwards).
     */
    public static void message(GuiGraphicsExtractor g, Font font, String text, int color, int cx, int y, int maxWidth) {
        if (text == null || text.isEmpty()) return;
        String icon = color == RED ? "⚠ " : color == GREEN ? "✔ " : "";
        boolean hasIcon = !text.isEmpty() && "✔⚠ℹ■▶⏸●★".indexOf(text.charAt(0)) >= 0;
        String full = hasIcon ? text : icon + text;
        List<FormattedCharSequence> lines = font.split(Component.literal(full), Math.max(60, maxWidth - 16));
        if (lines.size() > 3) lines = lines.subList(0, 3);
        int w = 0;
        for (FormattedCharSequence l : lines) w = Math.max(w, font.width(l));
        int h = lines.size() * 10;
        int top = y - (lines.size() - 1) * 10;
        card(g, cx - w / 2 - 8, top - 4, w + 16, h + 6, 0xE0101018, withAlpha(color, 0.75f));
        g.fill(cx - w / 2 - 7, top - 2, cx - w / 2 - 5, top + h, color);
        for (int i = 0; i < lines.size(); i++) g.centeredText(font, lines.get(i), cx + 1, top + i * 10, color);
    }

    /** A key drawn like a keyboard key: [F6]. Returns its width. */
    public static int keycap(GuiGraphicsExtractor g, Font font, String key, int x, int y) {
        int w = Math.max(18, font.width(key) + 8);
        g.fill(x, y, x + w, y + 14, 0xFF2A2A33);
        g.fill(x, y + 12, x + w, y + 14, 0xFF15151A);
        g.outline(x, y, w, 14, 0xFF8A8A96);
        g.centeredText(font, key, x + w / 2, y + 3, WHITE);
        return w;
    }

    /** "Page 2 of 3" between the page arrows. */
    public static void pageLabel(GuiGraphicsExtractor g, Font font, int page, int pages, int cx, int y) {
        if (pages > 1) g.centeredText(font, "Page " + (page + 1) + " of " + pages, cx, y, GREY);
    }

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    /** The item's 16x16 icon, or nothing if the id is unknown. */
    public static void itemIcon(GuiGraphicsExtractor g, String itemId, int x, int y) {
        ItemStack s = ICONS.computeIfAbsent(itemId == null ? "" : itemId, id -> {
            try {
                String base = id.contains("[") ? id.substring(0, id.indexOf('[')) : id;
                Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(base));
                return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
            } catch (RuntimeException e) {
                return ItemStack.EMPTY;
            }
        });
        if (!s.isEmpty()) g.item(s, x, y);
    }

    // ---- text helpers ----------------------------------------------------------------------

    /** Cuts the text with "…" so it fits in maxWidth pixels. */
    public static String fit(Font font, String s, int maxWidth) {
        if (font.width(s) <= maxWidth) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("…"))) + "…";
    }

    /** What to press for a mapping, e.g. "P+R" (combo), "P" (settings) or "not set". */
    public static String key(String mappingName) {
        try {
            return dev.buildingmod.macro.keys.ComboKeys.shortcut(mappingName);
        } catch (RuntimeException e) {
            return "?";
        }
    }

    public static String itemId(ItemStack s) {
        return s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    public static String heldItemId() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? "" : itemId(mc.player.getInventory().getSelectedItem());
    }

    /** "minecraft:oak_planks" -> "Oak planks". */
    public static String itemName(String id) {
        if (id == null || id.isEmpty()) return "";
        String s = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        if (s.contains("[")) s = s.substring(0, s.indexOf('['));
        s = s.replace('_', ' ');
        return s.isEmpty() ? id : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** "autoEatAtFood" -> "Auto eat at food". */
    public static String humanize(String field) {
        StringBuilder sb = new StringBuilder();
        for (char c : field.toCharArray()) {
            if (Character.isUpperCase(c) && !sb.isEmpty()) sb.append(' ').append(Character.toLowerCase(c));
            else sb.append(sb.isEmpty() ? Character.toUpperCase(c) : c);
        }
        return sb.toString();
    }

    private static final java.util.regex.Pattern AUTO_NAME =
            java.util.regex.Pattern.compile("macro_(\\d{4})-(\\d{2})-(\\d{2})_(\\d{2})-(\\d{2})(?:-\\d{2})?(.*)");
    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
            "Nov", "Dec"};

    /**
     * A name a person can read: "macro_2026-12-13_02-28-48" -> "Recording, today 02:28" (or
     * "yesterday", or "13 Dec 02:28"). Names someone typed stay as they are. Only for showing;
     * the file keeps its real name.
     */
    public static String friendlyName(String name) {
        if (name == null) return "";
        java.util.regex.Matcher m = AUTO_NAME.matcher(name);
        if (!m.matches()) return name;
        try {
            java.time.LocalDate d = java.time.LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
            java.time.LocalDate today = java.time.LocalDate.now();
            String day = d.equals(today) ? "today" : d.equals(today.minusDays(1)) ? "yesterday"
                    : d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1];
            String rest = m.group(6).replace('_', ' ').trim();
            return "Recording, " + day + " " + m.group(4) + ":" + m.group(5) + (rest.isEmpty() ? "" : " " + rest);
        } catch (RuntimeException e) {
            return name;
        }
    }

    public static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
