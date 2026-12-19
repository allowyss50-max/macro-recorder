package dev.buildingmod.macro.homes;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the recorded homes in {@code config/macrorecorder/homes.json} so they survive restarts.
 * Names are unique (case-insensitive): saving a home with an existing name replaces it.
 */
public final class HomeStore {
    static final int FORMAT = 1;

    private final Path file;
    private final List<Home> homes = new ArrayList<>();

    public HomeStore(Path file) {
        this.file = file;
    }

    public synchronized List<Home> all() {
        return List.copyOf(homes);
    }

    public synchronized Optional<Home> get(String name) {
        return homes.stream().filter(h -> h.name().equalsIgnoreCase(name)).findFirst();
    }

    public synchronized void put(Home home) throws IOException {
        homes.removeIf(h -> h.name().equalsIgnoreCase(home.name()));
        homes.add(home);
        save();
    }

    public synchronized boolean remove(String name) throws IOException {
        boolean removed = homes.removeIf(h -> h.name().equalsIgnoreCase(name));
        if (removed) save();
        return removed;
    }

    /** First free "home_N" name. */
    public synchronized String nextDefaultName() {
        for (int i = 1; ; i++) {
            String n = "home_" + i;
            if (get(n).isEmpty()) return n;
        }
    }

    public synchronized void load() throws IOException {
        homes.clear();
        if (!Files.exists(file)) return;
        homes.addAll(decode(Files.readString(file, StandardCharsets.UTF_8)));
    }

    private void save() throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, encode(homes), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ---- JSON ----

    static String encode(List<Home> homes) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        JsonArray arr = new JsonArray();
        for (Home h : homes) {
            JsonObject o = new JsonObject();
            o.addProperty("name", h.name());
            o.addProperty("dimension", h.dimension());
            o.addProperty("x", h.x());
            o.addProperty("y", h.y());
            o.addProperty("z", h.z());
            o.addProperty("settleTicks", h.settleTicks());
            o.addProperty("createdAt", h.createdAtMillis());
            JsonArray steps = new JsonArray();
            for (TeleportStep s : h.steps()) {
                JsonObject so = new JsonObject();
                so.addProperty("kind", s.kind());
                so.addProperty("delayTicks", s.delayTicks());
                if (s.isCommand()) {
                    so.addProperty("command", s.command());
                } else {
                    so.addProperty("title", s.title());
                    so.addProperty("slot", s.slot());
                    so.addProperty("button", s.button());
                    so.addProperty("clickType", s.clickType());
                    so.addProperty("expectedItemId", s.expectedItemId());
                    so.addProperty("mouseX", s.mouseX());
                    so.addProperty("mouseY", s.mouseY());
                    JsonArray path = new JsonArray();
                    for (double d : s.mousePath()) path.add(Math.round(d * 10000) / 10000.0);
                    so.add("mousePath", path);
                }
                steps.add(so);
            }
            o.add("steps", steps);
            arr.add(o);
        }
        root.add("homes", arr);
        return root.toString();
    }

    static List<Home> decode(String json) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            List<Home> out = new ArrayList<>();
            for (JsonElement e : root.getAsJsonArray("homes")) {
                JsonObject o = e.getAsJsonObject();
                List<TeleportStep> steps = new ArrayList<>();
                for (JsonElement se : o.getAsJsonArray("steps")) {
                    JsonObject so = se.getAsJsonObject();
                    int delay = intOr(so, "delayTicks", 0);
                    if (TeleportStep.COMMAND.equals(str(so, "kind"))) {
                        steps.add(TeleportStep.command(str(so, "command"), delay));
                    } else {
                        JsonArray p = so.has("mousePath") ? so.getAsJsonArray("mousePath") : new JsonArray();
                        double[] path = new double[p.size()];
                        for (int i = 0; i < path.length; i++) path[i] = p.get(i).getAsDouble();
                        steps.add(TeleportStep.guiClick(str(so, "title"), intOr(so, "slot", -1),
                                intOr(so, "button", 0), str(so, "clickType"), str(so, "expectedItemId"),
                                dblOr(so, "mouseX"), dblOr(so, "mouseY"), path, delay));
                    }
                }
                out.add(new Home(str(o, "name"), str(o, "dimension"), o.get("x").getAsInt(), o.get("y").getAsInt(),
                        o.get("z").getAsInt(), steps, intOr(o, "settleTicks", 40),
                        o.has("createdAt") ? o.get("createdAt").getAsLong() : 0L));
            }
            return out;
        } catch (RuntimeException ex) {
            throw new IOException("homes.json is not valid: " + ex.getMessage(), ex);
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static int intOr(JsonObject o, String k, int def) {
        return o.has(k) ? o.get(k).getAsInt() : def;
    }

    private static double dblOr(JsonObject o, String k) {
        return o.has(k) ? o.get(k).getAsDouble() : 0;
    }
}
