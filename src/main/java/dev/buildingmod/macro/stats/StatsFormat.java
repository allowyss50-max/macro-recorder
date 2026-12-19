package dev.buildingmod.macro.stats;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Turns the numbers into short plain-English text (pure, tested). */
public final class StatsFormat {
    private StatsFormat() {}

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);

    /** 1234 -> "1,234". */
    public static String number(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    /** 4500 -> "4,500"; 12.5 -> "12.50"; 0 -> "0". */
    public static String money(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.format(Locale.ROOT, "%,.0f", v);
        return String.format(Locale.ROOT, "%,.2f", v);
    }

    /** 0 -> "0 s", 75_000 -> "1 min 15 s", 3_900_000 -> "1 h 5 min". */
    public static String duration(long ms) {
        long s = Math.max(0, ms) / 1000;
        if (s < 60) return s + " s";
        long m = s / 60;
        if (m < 60) return m + " min " + (s % 60) + " s";
        long h = m / 60;
        return h + " h " + (m % 60) + " min";
    }

    public static String when(long epochMs, ZoneId zone) {
        if (epochMs <= 0) return "";
        return WHEN.format(Instant.ofEpochMilli(epochMs).atZone(zone));
    }

    public static String rate(BuildStats s) {
        double r = s.blocksPerMinute();
        if (r <= 0) return "–";
        return r >= 10 ? String.valueOf(Math.round(r)) : String.format(Locale.ROOT, "%.1f", r);
    }

    /** "Finished", "Stopped: Low health", "Still building", "The game closed". */
    public static String result(BuildStats s) {
        return switch (s.result) {
            case RUNNING -> "Still building";
            case FINISHED -> "Finished";
            case STOPPED -> s.reason == null || s.reason.isBlank() ? "Stopped" : "Stopped: " + s.reason;
            case INTERRUPTED -> "The game closed before the end";
        };
    }

    /** The end-of-build check in one line, or "" when no check ran. */
    public static String check(BuildStats s) {
        if (s.checked < 0) return "";
        if (s.wrong == 0) return "all " + number(s.checked) + " blocks right";
        String t = number(s.wrong) + " wrong, " + number(s.fixed) + " fixed";
        return s.stillWrong > 0 ? t + ", " + number(s.stillWrong) + " still wrong" : t;
    }

    /** One chat line at the end of a build. */
    public static String chatSummary(BuildStats s) {
        StringBuilder b = new StringBuilder();
        b.append(s.result == BuildStats.Result.FINISHED ? "§a[Macro] ≡ Done! " : "§e[Macro] ≡ ");
        b.append('"').append(s.name).append("\": ");
        b.append(number(s.placed)).append(s.placed == 1 ? " block placed" : " blocks placed");
        if (s.broken > 0) b.append(", ").append(number(s.broken)).append(" broken");
        b.append(" in ").append(duration(s.activeMs));
        if (s.blocksPerMinute() > 0) b.append(" (").append(rate(s)).append(" a minute)");
        if (s.moneySpent >= 0.005) b.append(", spent ").append(money(s.moneySpent)).append(" on /shop");
        if (s.fixed > 0) b.append(", fixed ").append(number(s.fixed));
        b.append(". Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.settings") + " → Build stats to see more.");
        return b.toString();
    }

    /** Totals over many builds: {builds, placed, broken, activeMs, money}. */
    public record Totals(int builds, long placed, long broken, long activeMs, double money) {}

    public static Totals totals(List<BuildStats> all) {
        long placed = 0, broken = 0, ms = 0;
        double money = 0;
        for (BuildStats s : all) {
            placed += s.placed;
            broken += s.broken;
            ms += s.activeMs;
            money += s.moneySpent;
        }
        return new Totals(all.size(), placed, broken, ms, money);
    }
}
