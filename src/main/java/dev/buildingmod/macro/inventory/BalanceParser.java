package dev.buildingmod.macro.inventory;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure logic: finds the player's balance in scoreboard sidebar lines, e.g. "Balance: $1,234.50",
 * "Money 12.5k", "§6Coins: §f3 400". If Settings.balanceScoreboardHint is set, only lines containing it
 * (case-insensitive) are used; otherwise lines with a money keyword or a currency sign.
 */
final class BalanceParser {
    private BalanceParser() {}

    private static final String[] KEYWORDS = {"balance", "money", "coins", "coin", "bal", "cash", "purse", "gold", "$", "€", "⛃"};
    private static final Pattern NUMBER = Pattern.compile(
            "(-?\\d{1,3}(?:[,' \\u00a0]\\d{3})+(?:\\.\\d+)?|-?\\d+(?:[.,]\\d+)?)\\s*([kKmMbB])?(?![\\w])");
    private static final Pattern FORMAT = Pattern.compile("§.");

    /** NaN if nothing found. */
    static double parse(List<String> lines, String hint) {
        String h = hint == null ? "" : hint.trim().toLowerCase(Locale.ROOT);
        for (String raw : lines) {
            String line = strip(raw);
            String lower = line.toLowerCase(Locale.ROOT);
            boolean match;
            if (!h.isEmpty()) match = lower.contains(h);
            else {
                match = false;
                for (String k : KEYWORDS) if (lower.contains(k)) { match = true; break; }
            }
            if (!match) continue;
            // look for the number after the hint/keyword first, else anywhere in the line
            String tail = line;
            int at = h.isEmpty() ? -1 : lower.indexOf(h);
            if (at >= 0) tail = line.substring(at + h.length());
            double v = firstNumber(tail);
            if (Double.isNaN(v) && tail != line) v = firstNumber(line);
            if (!Double.isNaN(v)) return v;
        }
        return Double.NaN;
    }

    static String strip(String s) {
        return s == null ? "" : FORMAT.matcher(s).replaceAll("");
    }

    static double firstNumber(String s) {
        Matcher m = NUMBER.matcher(s);
        if (!m.find()) return Double.NaN;
        String num = m.group(1);
        // "1,234.5" / "1 234" / "1'234" -> grouping; "12,5" (one comma, not 3 digits after) -> decimal comma
        if (num.matches("-?\\d{1,3}(?:[,' \\u00a0]\\d{3})+(?:\\.\\d+)?")) num = num.replaceAll("[,' \\u00a0]", "");
        else num = num.replace(',', '.');
        double v;
        try {
            v = Double.parseDouble(num);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
        String suffix = m.group(2);
        if (suffix != null) {
            switch (Character.toLowerCase(suffix.charAt(0))) {
                case 'k' -> v *= 1_000;
                case 'm' -> v *= 1_000_000;
                case 'b' -> v *= 1_000_000_000;
                default -> { }
            }
        }
        return v;
    }
}
