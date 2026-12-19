package dev.buildingmod.macro.exec;

/** Pure estimate of the remaining time from progress so far (unit-tested). */
public final class Eta {
    private Eta() {}

    /** Remaining ticks, or -1 while there is not enough data (under 2 % or under 2 s). */
    public static long remainingTicks(long elapsedTicks, double progress) {
        if (progress <= 0.02 || elapsedTicks < 40) return -1;
        if (progress >= 1) return 0;
        return Math.round(elapsedTicks * (1 - progress) / progress);
    }

    /** "1:05:03", "4:07", "0:09". */
    public static String format(long ticks) {
        if (ticks < 0) return "--:--";
        long s = ticks / 20;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, sec) : String.format("%d:%02d", m, sec);
    }

    /** "[█████░░░░░]" with `width` cells. */
    public static String bar(double progress, int width) {
        int full = (int) Math.round(Math.max(0, Math.min(1, progress)) * width);
        return "[" + "█".repeat(full) + "░".repeat(width - full) + "]";
    }
}
