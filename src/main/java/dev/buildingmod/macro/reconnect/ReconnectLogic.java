package dev.buildingmod.macro.reconnect;

import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Pure rules for reconnecting and lobby detection (unit-tested, no Minecraft classes). */
public final class ReconnectLogic {
    private ReconnectLogic() {}

    /** Longest wait between attempts. */
    public static final int MAX_DELAY_SECONDS = 300;
    /** Give up after this many failed attempts in a row. */
    public static final int MAX_ATTEMPTS = 20;
    /** Reason text our own safety module uses when it leaves below 1 heart. */
    static final String OWN_LOW_HEALTH_MARK = "[Macro Recorder] Left the world";

    /** "Play.Example.net:25565 " -> "play.example.net". */
    public static String normalizeAddress(String address) {
        if (address == null) return "";
        String a = address.trim().toLowerCase(Locale.ROOT);
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        while (a.endsWith(".")) a = a.substring(0, a.length() - 1);
        return a;
    }

    public static boolean sameServer(String a, String b) {
        String x = normalizeAddress(a);
        return !x.isEmpty() && x.equals(normalizeAddress(b));
    }

    /** Exponential backoff: base, 2x, 4x... capped at 5 minutes. attempt starts at 1. */
    public static int backoffSeconds(int baseSeconds, int attempt) {
        int base = Math.max(1, baseSeconds);
        long d = (long) base << Math.min(Math.max(0, attempt - 1), 20);
        return (int) Math.min(MAX_DELAY_SECONDS, d);
    }

    /**
     * Should a disconnect with this reason be retried? Not our own below-1-heart exit (also caught by
     * the health check), and not bans or a whitelist, which would just loop.
     */
    public static boolean shouldReconnect(String reason, float lastHealth) {
        if (lastHealth > 0f && lastHealth < 2f) return false;
        String r = reason == null ? "" : reason;
        if (r.contains(OWN_LOW_HEALTH_MARK)) return false;
        String low = r.toLowerCase(Locale.ROOT);
        return !(low.contains("banned") || low.contains("not whitelisted") || low.contains("whitelist"));
    }

    /** Case-insensitive regex find; an invalid regex falls back to "contains". Empty pattern never matches. */
    public static boolean matches(String pattern, String text) {
        if (pattern == null || pattern.isBlank() || text == null) return false;
        try {
            return Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).find();
        } catch (PatternSyntaxException e) {
            return text.toLowerCase(Locale.ROOT).contains(pattern.toLowerCase(Locale.ROOT));
        }
    }

    /** Strips Minecraft § formatting codes, which some servers put straight into strings. */
    public static String stripFormatting(String s) {
        return s == null ? "" : s.replaceAll("(?i)§[0-9a-fk-orx]", "");
    }

    /** "/server survival" -> "server survival". */
    public static String commandWithoutSlash(String cmd) {
        String c = cmd == null ? "" : cmd.trim();
        while (c.startsWith("/")) c = c.substring(1);
        return c.trim();
    }
}
