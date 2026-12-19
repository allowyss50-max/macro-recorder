package dev.buildingmod.macro.resume;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Locale;

/**
 * X2: where a build was when it last saved (pure, unit-tested). The program itself is saved next to
 * it in its own file (written once per start, this one every couple of seconds).
 *
 * @param world    where it ran: server address ("play.example.net") or "singleplayer:&lt;world name&gt;"
 * @param name     program name, for the screen
 * @param rep      repetition (0-based)
 * @param segment  segment of the step running when saved
 * @param index    action index in that segment (0 = from the start of the segment)
 * @param reps     total repetitions (Integer.MAX_VALUE = loop)
 * @param progress 0..1 of the whole run, for the screen
 * @param clearing the area clearing was not finished yet
 * @param fixing   it was in the fix passes after the end-of-build check (resume = check again)
 * @param loop     loop mode was on
 * @param savedAt  epoch millis of the save
 * @param reason   why it stopped ("" = Minecraft closed or crashed while it ran)
 */
public record ResumeState(String world, String name, int rep, int segment, int index, int reps, double progress,
                          boolean clearing, boolean fixing, boolean loop, long savedAt, String reason) {
    public static final int FORMAT = 1;

    public ResumeState {
        world = world == null ? "" : world;
        name = name == null || name.isBlank() ? "Unnamed" : name;
        reason = reason == null ? "" : reason;
        progress = Double.isNaN(progress) ? 0 : Math.max(0, Math.min(1, progress));
    }

    public ResumeState at(int rep, int segment, int index, double progress, boolean clearing, long now) {
        return new ResumeState(world, name, rep, segment, index, reps, progress, clearing, fixing, loop, now, reason);
    }

    public ResumeState withFixing(boolean fixing, long now) {
        return new ResumeState(world, name, rep, segment, index, reps, progress, clearing, fixing, loop, now, reason);
    }

    public ResumeState withReason(String reason, long now) {
        return new ResumeState(world, name, rep, segment, index, reps, progress, clearing, fixing, loop, now, reason);
    }

    public String encode() {
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        o.addProperty("world", world);
        o.addProperty("name", name);
        o.addProperty("rep", rep);
        o.addProperty("segment", segment);
        o.addProperty("index", index);
        o.addProperty("reps", reps);
        o.addProperty("progress", progress);
        o.addProperty("clearing", clearing);
        o.addProperty("fixing", fixing);
        o.addProperty("loop", loop);
        o.addProperty("savedAt", savedAt);
        o.addProperty("reason", reason);
        return o.toString();
    }

    /** null when the text is not a saved position (missing, broken, newer format). */
    public static ResumeState decode(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (!o.has("format") || o.get("format").getAsInt() > FORMAT) return null;
            return new ResumeState(str(o, "world"), str(o, "name"), num(o, "rep"), num(o, "segment"), num(o, "index"),
                    o.has("reps") ? o.get("reps").getAsInt() : 1,
                    o.has("progress") ? o.get("progress").getAsDouble() : 0,
                    bool(o, "clearing"), bool(o, "fixing"), bool(o, "loop"),
                    o.has("savedAt") ? o.get("savedAt").getAsLong() : 0, str(o, "reason"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- rules ---------------------------------------------------------------------------

    /**
     * Stops after which there is nothing to continue: you stopped it yourself (F9, Stop button) or a
     * co-op team-mate stopped the whole team. Every other stop (disconnect, low health, an error, a
     * block that would not place) keeps the save so you can continue later.
     */
    public static boolean stoppedOnPurpose(String reason) {
        if (reason == null) return false;
        String r = reason.toLowerCase(Locale.ROOT);
        return r.startsWith("stopped by you") || r.startsWith("co-op run stopped by") || r.equals("restarted");
    }

    /** Same server or world, ignoring case and spaces around it. */
    public boolean sameWorld(String other) {
        return other != null && !world.isEmpty() && world.trim().equalsIgnoreCase(other.trim());
    }

    /** "62%". */
    public String percent() {
        return Math.round(progress * 100) + "%";
    }

    /** "round 2 of 3", "round 4 (loop)", or "" for a single run. */
    public String roundText() {
        if (loop || reps == Integer.MAX_VALUE) return "round " + (rep + 1) + " (loop)";
        if (reps <= 1) return "";
        return "round " + (rep + 1) + " of " + reps;
    }

    /** "just now", "5 minutes ago", "2 hours ago", "3 days ago". */
    public static String ago(long savedAt, long now) {
        long s = Math.max(0, (now - savedAt) / 1000);
        if (s < 60) return "just now";
        long m = s / 60;
        if (m < 60) return m + (m == 1 ? " minute ago" : " minutes ago");
        long h = m / 60;
        if (h < 48) return h + (h == 1 ? " hour ago" : " hours ago");
        long d = h / 24;
        return d + " days ago";
    }

    /** Plain-words reason for the screen. */
    public String whyText() {
        if (reason.isEmpty()) return "Minecraft closed or crashed while it was building.";
        return "It stopped: " + reason + ".";
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        return o.has(k) ? o.get(k).getAsInt() : 0;
    }

    private static boolean bool(JsonObject o, String k) {
        return o.has(k) && o.get(k).getAsBoolean();
    }
}
