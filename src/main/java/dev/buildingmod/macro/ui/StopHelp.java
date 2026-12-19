package dev.buildingmod.macro.ui;

import java.util.Locale;

/**
 * Turns a stop reason into a short "what to do now" tip, so every stop message says what happened
 * AND what to do. Pure text (no Minecraft calls) so it can be unit tested.
 */
public final class StopHelp {
    private StopHelp() {}

    /** A tip for the reason, or "" when none is needed (e.g. you stopped it yourself). */
    public static String tip(String reason, String playKey) {
        if (reason == null || reason.isBlank()) return "";
        String r = reason.toLowerCase(Locale.ROOT);
        String again = " Then press " + playKey + " to try again.";
        if (r.contains("stopped by you") || r.contains("smoke test") || r.contains("restarted")) return "";
        if (r.contains("left the world") || r.contains("below 1 heart")) return "Heal up before you start again.";
        if (r.startsWith("out of") || r.contains("missing") || r.contains("no source"))
            return "Put more in your inventory, or add a chest or /shop for it in Settings → Item sources." + again;
        if (r.contains("stuck")) return "Clear the way or stand closer to the build." + again;
        if (r.contains("against")) return "There is no block to build on there. Hold a stick to check where the build is." + again;
        if (r.contains("did not teleport")) return "Check the command works when you type it yourself." + again;
        if (r.contains("did not open") || r.contains("to open") || r.contains("slot") || r.contains("click"))
            return "The server menu looks different than when you recorded it. Record that part again.";
        if (r.contains("could not place") || r.contains("could not break"))
            return "Something is in the way, or you can't build there (spawn protection?)." + again;
        if (r.contains("combat") || r.contains("kill")) return "Deal with the mob yourself." + again;
        if (r.contains("tool")) return "Put a fresh tool in your inventory or a source chest." + again;
        if (r.contains("craft")) return "Craft it yourself or turn off Settings → Items → Craft missing items." + again;
        if (r.contains("pushed") || r.contains("water") || r.contains("lava") || r.contains("drift") || r.contains("fell"))
            return "Get back to a safe spot." + again;
        if (r.contains("co-op")) return "";
        if (r.contains("nothing to run")) return "This recording has no steps the mod understands. Record it again.";
        return "Fix what it says." + again;
    }
}
