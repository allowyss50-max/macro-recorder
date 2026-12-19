package dev.buildingmod.macro.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON format of a library file / export (format 1). Self-contained: the raw recording is stored
 * inside, so an exported file works on another computer. Frames are compact arrays:
 * [yaw, pitch, hotbarSlot, "0101" (down bits), [clicks] (omitted when all zero), {detail}].
 * {detail} (optional, full-detail recordings): {"p":[x,y,z], "f":flags, "l":[t,yaw,pitch, ...]}; when it is
 * present, clicks is always written (an empty [] when all zero) so older mod versions, which read index 4
 * as clicks and ignore the rest, still load the file. The format number stays 1.
 */
public final class ProgramCodec {
    public static final int FORMAT = 1;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private ProgramCodec() {}

    public static String encode(MacroProgram p) {
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        o.addProperty("name", p.name());
        o.addProperty("repetitions", p.repetitions());
        if (p.raw() != null) o.add("raw", recording(p.raw()));
        JsonArray segs = new JsonArray();
        if (p.segments() != null) for (Segment s : p.segments()) segs.add(segment(s));
        o.add("segments", segs);
        JsonArray pls = new JsonArray();
        if (p.placements() != null) {
            for (Placement pl : p.placements()) {
                JsonObject j = new JsonObject();
                j.add("origin", pos(pl.origin()));
                j.addProperty("rotation", pl.rotation().name());
                pls.add(j);
            }
        }
        o.add("placements", pls);
        return GSON.toJson(o);
    }

    public static MacroProgram decode(String json) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        int format = o.has("format") ? o.get("format").getAsInt() : FORMAT;
        if (format > FORMAT) throw new IllegalArgumentException("File is from a newer mod version (format " + format + ")");
        String name = o.get("name").getAsString();
        int reps = o.has("repetitions") ? Math.max(1, o.get("repetitions").getAsInt()) : 1;
        Recording raw = o.has("raw") && o.get("raw").isJsonObject() ? recording(o.getAsJsonObject("raw")) : null;
        List<Segment> segs = new ArrayList<>();
        for (JsonElement e : arr(o, "segments")) segs.add(segment(e.getAsJsonObject()));
        List<Placement> pls = new ArrayList<>();
        for (JsonElement e : arr(o, "placements")) {
            JsonObject j = e.getAsJsonObject();
            pls.add(new Placement(pos(j.getAsJsonArray("origin")), Rotation.valueOf(j.get("rotation").getAsString())));
        }
        // Keep placements the same size as segments (contract): default = recorded origin, no rotation.
        while (pls.size() < segs.size()) pls.add(new Placement(segs.get(pls.size()).recordedOrigin(), Rotation.NONE));
        while (pls.size() > segs.size()) pls.remove(pls.size() - 1);
        return new MacroProgram(name, raw, segs, pls, reps);
    }

    /** Same program with a new name (used when importing over an existing name). */
    public static MacroProgram renamed(MacroProgram p, String name) {
        Recording r = p.raw();
        Recording raw = r == null ? null : new Recording(name, r.createdAtMillis(), r.keyIds(), r.frames(),
                r.startX(), r.startY(), r.startZ());
        return new MacroProgram(name, raw, p.segments(), p.placements(), p.repetitions());
    }

    public static MacroProgram withRepetitions(MacroProgram p, int reps) {
        return new MacroProgram(p.name(), p.raw(), p.segments(), p.placements(), Math.max(1, reps));
    }

    /** A program made from a raw recording only (no segments yet), so v1 recordings can live in the library. */
    public static MacroProgram fromRecording(Recording r, int reps) {
        return new MacroProgram(r.name(), r, List.of(), List.of(), Math.max(1, reps));
    }

    // ---- recording ----

    static JsonObject recording(Recording r) {
        JsonObject o = new JsonObject();
        o.addProperty("name", r.name());
        o.addProperty("createdAt", r.createdAtMillis());
        JsonArray keys = new JsonArray();
        r.keyIds().forEach(keys::add);
        o.add("keyIds", keys);
        JsonArray start = new JsonArray();
        start.add(r.startX());
        start.add(r.startY());
        start.add(r.startZ());
        o.add("start", start);
        JsonArray frames = new JsonArray();
        for (Frame f : r.frames()) {
            JsonArray a = new JsonArray();
            a.add(f.yaw());
            a.add(f.pitch());
            a.add(f.hotbarSlot());
            StringBuilder bits = new StringBuilder();
            for (boolean b : f.down()) bits.append(b ? '1' : '0');
            a.add(bits.toString());
            boolean anyClick = false;
            for (int c : f.clicks()) anyClick |= c != 0;
            JsonObject detail = detail(f);
            if (anyClick) {
                JsonArray c = new JsonArray();
                for (int v : f.clicks()) c.add(v);
                a.add(c);
            } else if (detail != null) {
                a.add(new JsonArray());
            }
            if (detail != null) a.add(detail);
            frames.add(a);
        }
        o.add("frames", frames);
        return o;
    }

    static Recording recording(JsonObject o) {
        List<String> keys = new ArrayList<>();
        for (JsonElement e : arr(o, "keyIds")) keys.add(e.getAsString());
        JsonArray start = o.getAsJsonArray("start");
        List<Frame> frames = new ArrayList<>();
        for (JsonElement e : arr(o, "frames")) {
            JsonArray a = e.getAsJsonArray();
            String bits = a.get(3).getAsString();
            boolean[] down = new boolean[keys.size()];
            for (int i = 0; i < down.length && i < bits.length(); i++) down[i] = bits.charAt(i) == '1';
            int[] clicks = new int[keys.size()];
            if (a.size() > 4) {
                JsonArray c = a.get(4).getAsJsonArray();
                for (int i = 0; i < clicks.length && i < c.size(); i++) clicks[i] = c.get(i).getAsInt();
            }
            float[] look = null;
            double[] pos = null;
            int flags = Frame.UNKNOWN;
            if (a.size() > 5 && a.get(5).isJsonObject()) {
                JsonObject d = a.get(5).getAsJsonObject();
                if (d.has("p") && d.get("p").isJsonArray() && d.getAsJsonArray("p").size() == 3) {
                    JsonArray pa = d.getAsJsonArray("p");
                    pos = new double[]{pa.get(0).getAsDouble(), pa.get(1).getAsDouble(), pa.get(2).getAsDouble()};
                }
                if (d.has("f")) flags = d.get("f").getAsInt();
                if (d.has("l") && d.get("l").isJsonArray()) look = look(d.getAsJsonArray("l"));
            }
            frames.add(new Frame(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsInt(), down, clicks,
                    look, pos, flags));
        }
        return new Recording(o.get("name").getAsString(), o.get("createdAt").getAsLong(), keys, frames,
                start.get(0).getAsDouble(), start.get(1).getAsDouble(), start.get(2).getAsDouble());
    }

    /** Full-detail part of a frame, or null when it has none. */
    static JsonObject detail(Frame f) {
        if (!f.hasPos() && !f.hasFlags() && f.lookCount() == 0) return null;
        JsonObject d = new JsonObject();
        if (f.hasPos()) {
            JsonArray p = new JsonArray();
            for (double v : f.pos()) p.add(Math.round(v * 1e4) / 1e4);
            d.add("p", p);
        }
        if (f.hasFlags()) d.addProperty("f", f.flags());
        int n = f.lookCount();
        if (n > 0) {
            JsonArray l = new JsonArray();
            for (int i = 0; i < n * 3; i++) l.add(Math.round(f.look()[i] * 1000.0) / 1000.0);
            d.add("l", l);
        }
        return d;
    }

    /** Camera samples; ones whose time does not rise inside (0,1) are dropped. */
    static float[] look(JsonArray l) {
        int n = l.size() / 3;
        float[] out = new float[n * 3];
        int m = 0;
        float prevT = 0f;
        for (int i = 0; i < n; i++) {
            float t = l.get(3 * i).getAsFloat(), y = l.get(3 * i + 1).getAsFloat(), p = l.get(3 * i + 2).getAsFloat();
            if (!(t > prevT) || t >= 1f || !Float.isFinite(y) || !Float.isFinite(p)) continue;
            prevT = t;
            out[m++] = t;
            out[m++] = y;
            out[m++] = p;
        }
        if (m == 0) return null;
        return m == out.length ? out : java.util.Arrays.copyOf(out, m);
    }

    // ---- segments and actions ----

    static JsonObject segment(Segment s) {
        JsonObject o = new JsonObject();
        o.addProperty("index", s.index());
        o.add("origin", pos(s.recordedOrigin()));
        o.addProperty("dimension", s.dimension());
        JsonArray acts = new JsonArray();
        for (MacroAction a : s.actions()) acts.add(action(a));
        o.add("actions", acts);
        return o;
    }

    static Segment segment(JsonObject o) {
        List<MacroAction> acts = new ArrayList<>();
        for (JsonElement e : arr(o, "actions")) acts.add(action(e.getAsJsonObject()));
        return new Segment(o.get("index").getAsInt(), pos(o.getAsJsonArray("origin")),
                str(o, "dimension"), acts);
    }

    static JsonObject action(MacroAction a) {
        JsonObject o = new JsonObject();
        o.addProperty("type", a.getClass().getSimpleName());
        o.addProperty("tick", a.tick());
        switch (a) {
            case MacroAction.MoveTo m -> o.add("rel", pos(m.rel()));
            case MacroAction.PlaceBlock p -> {
                o.add("rel", pos(p.rel()));
                o.addProperty("blockId", p.blockId());
                o.addProperty("face", dir(p.face()));
            }
            case MacroAction.BreakBlock b -> {
                o.add("rel", pos(b.rel()));
                o.addProperty("blockId", b.blockId());
            }
            case MacroAction.UseOnBlock u -> {
                o.add("rel", pos(u.rel()));
                o.addProperty("face", dir(u.face()));
                o.addProperty("itemId", u.itemId());
            }
            case MacroAction.UseItem u -> o.addProperty("itemId", u.itemId());
            case MacroAction.Command c -> {
                o.addProperty("command", c.command());
                o.addProperty("teleports", c.teleports());
            }
            case MacroAction.GuiClick g -> {
                o.addProperty("title", g.title());
                o.addProperty("slot", g.slot());
                o.addProperty("button", g.button());
                o.addProperty("clickType", g.clickType());
                o.addProperty("expectedItemId", g.expectedItemId());
            }
            case MacroAction.RawInput r -> {
                Recording tmp = new Recording("", 0, keyIdsPlaceholder(r.frames()), r.frames(), 0, 0, 0);
                o.add("frames", recording(tmp).getAsJsonArray("frames"));
            }
        }
        return o;
    }

    static MacroAction action(JsonObject o) {
        int tick = o.get("tick").getAsInt();
        String type = o.get("type").getAsString();
        return switch (type) {
            case "MoveTo" -> new MacroAction.MoveTo(tick, pos(o.getAsJsonArray("rel")));
            case "PlaceBlock" -> new MacroAction.PlaceBlock(tick, pos(o.getAsJsonArray("rel")), str(o, "blockId"),
                    dir(str(o, "face")));
            case "BreakBlock" -> new MacroAction.BreakBlock(tick, pos(o.getAsJsonArray("rel")), str(o, "blockId"));
            case "UseOnBlock" -> new MacroAction.UseOnBlock(tick, pos(o.getAsJsonArray("rel")), dir(str(o, "face")),
                    str(o, "itemId"));
            case "UseItem" -> new MacroAction.UseItem(tick, str(o, "itemId"));
            case "Command" -> new MacroAction.Command(tick, str(o, "command"),
                    o.has("teleports") && o.get("teleports").getAsBoolean());
            case "GuiClick" -> new MacroAction.GuiClick(tick, str(o, "title"), o.get("slot").getAsInt(),
                    o.get("button").getAsInt(), str(o, "clickType"), str(o, "expectedItemId"));
            case "RawInput" -> {
                JsonArray frames = o.getAsJsonArray("frames");
                int keys = 0;
                for (JsonElement e : frames) keys = Math.max(keys, e.getAsJsonArray().get(3).getAsString().length());
                JsonObject rec = new JsonObject();
                rec.addProperty("name", "");
                rec.addProperty("createdAt", 0);
                JsonArray ids = new JsonArray();
                for (int i = 0; i < keys; i++) ids.add("k" + i);
                rec.add("keyIds", ids);
                JsonArray start = new JsonArray();
                start.add(0);
                start.add(0);
                start.add(0);
                rec.add("start", start);
                rec.add("frames", frames);
                yield new MacroAction.RawInput(tick, recording(rec).frames());
            }
            default -> throw new IllegalArgumentException("Unknown action type " + type);
        };
    }

    private static List<String> keyIdsPlaceholder(List<Frame> frames) {
        int n = 0;
        for (Frame f : frames) n = Math.max(n, Math.max(f.down().length, f.clicks().length));
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) ids.add("k" + i);
        return ids;
    }

    // ---- small helpers ----

    static JsonArray pos(BlockPos p) {
        JsonArray a = new JsonArray();
        a.add(p.getX());
        a.add(p.getY());
        a.add(p.getZ());
        return a;
    }

    static BlockPos pos(JsonArray a) {
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    static String dir(Direction d) {
        return d == null ? "" : d.name();
    }

    static Direction dir(String s) {
        return s == null || s.isEmpty() ? null : Direction.valueOf(s);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static JsonArray arr(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }
}
