package dev.buildingmod.macro.coop.panel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * X7: what one game window is doing, sent to the other co-op windows once a second
 * (message type {@link #TYPE}). Pure Java (Gson only) so it is tested in JUnit.
 *
 * @param state      what kind of thing it does now (decides the colour and icon)
 * @param activity   one short line, e.g. "Building \"house\"", "Paused", "Stopped: Low health"
 * @param progress   0..1 of the current build, -1 when there is none
 * @param items      the items it carries, most first (at most {@link #MAX_ITEMS}), item id -> count
 * @param freeSlots  empty slots in the main inventory (36 slots)
 */
public record TeamStatus(String player, State state, String activity, double progress, int placed,
                         float health, float maxHealth, int food, int x, int y, int z, String dimension,
                         String held, int freeSlots, Map<String, Integer> items, long sentAt) {

    public static final String TYPE = "team_status";
    public static final int MAX_ITEMS = 12;

    public enum State { IDLE, BUILDING, PAUSED, RECORDING, PLAYING, STOPPED, OFFLINE }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("player", player);
        o.addProperty("state", state.name());
        o.addProperty("activity", activity);
        o.addProperty("progress", progress);
        o.addProperty("placed", placed);
        o.addProperty("health", health);
        o.addProperty("maxHealth", maxHealth);
        o.addProperty("food", food);
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("dim", dimension);
        o.addProperty("held", held);
        o.addProperty("free", freeSlots);
        JsonObject it = new JsonObject();
        items.forEach(it::addProperty);
        o.add("items", it);
        o.addProperty("sentAt", sentAt);
        return o;
    }

    /** Reads a status; fromPlayer wins over the name in the body. Never throws (bad fields get defaults). */
    public static TeamStatus fromJson(String fromPlayer, JsonObject o) {
        State st;
        try {
            st = State.valueOf(str(o, "state", "IDLE"));
        } catch (IllegalArgumentException e) {
            st = State.IDLE;
        }
        Map<String, Integer> items = new LinkedHashMap<>();
        JsonElement ie = o == null ? null : o.get("items");
        if (ie != null && ie.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : ie.getAsJsonObject().entrySet()) {
                if (items.size() >= MAX_ITEMS) break;
                try {
                    items.put(e.getKey(), e.getValue().getAsInt());
                } catch (RuntimeException ignored) {
                    // skip a bad entry
                }
            }
        }
        String name = fromPlayer != null && !fromPlayer.isEmpty() ? fromPlayer : str(o, "player", "?");
        return new TeamStatus(name, st, str(o, "activity", ""), num(o, "progress", -1), (int) num(o, "placed", 0),
                (float) num(o, "health", 0), (float) num(o, "maxHealth", 20), (int) num(o, "food", 0),
                (int) num(o, "x", 0), (int) num(o, "y", 0), (int) num(o, "z", 0), str(o, "dim", ""),
                str(o, "held", ""), (int) num(o, "free", 0), items, (long) num(o, "sentAt", 0));
    }

    private static String str(JsonObject o, String k, String def) {
        try {
            JsonElement e = o == null ? null : o.get(k);
            return e == null || e.isJsonNull() ? def : e.getAsString();
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private static double num(JsonObject o, String k, double def) {
        try {
            JsonElement e = o == null ? null : o.get(k);
            return e == null || e.isJsonNull() ? def : e.getAsDouble();
        } catch (RuntimeException ex) {
            return def;
        }
    }

    /**
     * Inventory summary: adds up stacks of the same item and keeps the {@code max} biggest piles
     * (ties: first seen first). stacks = [itemId, count] pairs, empty ids skipped.
     */
    public static Map<String, Integer> summarize(List<Map.Entry<String, Integer>> stacks, int max) {
        Map<String, Integer> sum = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> s : stacks) {
            if (s.getKey() == null || s.getKey().isEmpty() || s.getValue() == null || s.getValue() <= 0) continue;
            sum.merge(s.getKey(), s.getValue(), Integer::sum);
        }
        List<Map.Entry<String, Integer>> l = new ArrayList<>(sum.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue())); // stable: ties keep their order
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : l) {
            if (out.size() >= max) break;
            out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** Seconds since this status was received (now - receivedAt), for "no news for 12 s". */
    public static boolean isStale(long receivedAt, long now, long staleMs) {
        return now - receivedAt > staleMs;
    }

    /** Horizontal + vertical block distance, or -1 in another dimension. */
    public int distanceTo(int ox, int oy, int oz, String odim) {
        if (dimension == null || !dimension.equals(odim)) return -1;
        double dx = x - ox, dy = y - oy, dz = z - oz;
        return (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
    }
}
