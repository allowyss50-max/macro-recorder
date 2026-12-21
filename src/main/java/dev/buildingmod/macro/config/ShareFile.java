package dev.buildingmod.macro.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * X8: the shareable ".mcmacro" file. One file = one recording, so a friend only has to drop it in
 * {@code config/macrorecorder/shared/} (or drag it onto the game window) and press Import.
 *
 * <p>Layout: gzip of a small JSON object
 * {@code {"mcmacro":1, "name", "author", "createdAt", "blocks", "steps", "seconds", "program": {...}, "events": "..."}}
 * where "program" is the normal library JSON ({@link ProgramCodec}) and the optional "events" is the
 * recording's .events file, so an imported recording plays exactly like it does on the sharer's computer. The header is there so the Import
 * screen can show "tower, by Alex, 120 blocks" without decoding the whole program.
 *
 * <p>{@link #read} also accepts the old plain {@code .json} exports (a bare program object), gzip or not.
 * Pure Java + Gson: no Minecraft classes, so it is unit-tested without the game.
 */
public final class ShareFile {
    public static final String EXT = ".mcmacro";
    public static final int FORMAT = 1;
    /** Refuse silly files (a zip bomb, a world save renamed by mistake). Real recordings are far smaller. */
    static final int MAX_BYTES = 64 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private ShareFile() {}

    /** What the Import screen shows for a file. blocks/steps/seconds are -1 when unknown (old files). */
    public record Info(String name, String author, long createdAtMillis, int blocks, int steps, int seconds) {
        public static Info unknown(String name) {
            return new Info(name, "", 0, -1, -1, -1);
        }
    }

    /**
     * A decoded file: the header, the program JSON to hand to {@link ProgramCodec#decode}, and the
     * recording's world events ({@code EventCodec} text) or null when the file has none (old files).
     */
    public record Contents(Info info, String programJson, String eventsText) {}

    public static byte[] write(Info info, String programJson) throws IOException {
        return write(info, programJson, null);
    }

    /**
     * eventsText: the recording's .events file (what lets playback aim clicks at the recorded block and
     * refill the hotbar like the recording did). null = leave it out.
     */
    public static byte[] write(Info info, String programJson, String eventsText) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("mcmacro", FORMAT);
        o.addProperty("name", info.name());
        o.addProperty("author", info.author() == null ? "" : info.author());
        o.addProperty("createdAt", info.createdAtMillis());
        o.addProperty("blocks", info.blocks());
        o.addProperty("steps", info.steps());
        o.addProperty("seconds", info.seconds());
        o.add("program", JsonParser.parseString(programJson));
        if (eventsText != null && !eventsText.isEmpty()) o.addProperty("events", eventsText);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bytes)) {
            gz.write(GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    /** Reads a .mcmacro (gzip) or an old .json export. Throws IOException with a plain-words reason. */
    public static Contents read(byte[] data) throws IOException {
        String text = text(data);
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(text);
            if (!e.isJsonObject()) throw new IOException("this is not a recording file");
            o = e.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("this is not a recording file", e);
        }
        if (o.has("mcmacro")) {
            int format = intOr(o, "mcmacro", FORMAT);
            if (format > FORMAT) throw new IOException("this file is from a newer version of the mod, update the mod");
            if (!o.has("program") || !o.get("program").isJsonObject()) throw new IOException("the file is damaged");
            JsonObject program = o.getAsJsonObject("program");
            String name = str(o, "name", str(program, "name", "unnamed"));
            Info info = new Info(name, str(o, "author", ""), longOr(o, "createdAt", 0),
                    intOr(o, "blocks", -1), intOr(o, "steps", -1), intOr(o, "seconds", -1));
            String events = str(o, "events", null);
            return new Contents(info, program.toString(), events == null || events.isEmpty() ? null : events);
        }
        // Old export: the bare library JSON.
        if (!o.has("name")) throw new IOException("this is not a recording file");
        return new Contents(Info.unknown(str(o, "name", "unnamed")), text, null);
    }

    private static String text(byte[] data) throws IOException {
        if (data.length > MAX_BYTES) throw new IOException("the file is too big to be a recording");
        boolean gzip = data.length >= 2 && (data[0] & 0xFF) == 0x1f && (data[1] & 0xFF) == 0x8b;
        if (!gzip) return new String(data, StandardCharsets.UTF_8);
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("the file is too big to be a recording");
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("the file")) throw e;
            throw new IOException("the file is damaged (could not unpack it)", e);
        }
    }

    /** "My Tower!" -> "My Tower!" minus characters Windows/macOS don't allow in file names. */
    public static String fileName(String name) {
        return AtomicFiles.safeName(name == null || name.isBlank() ? "unnamed" : name) + EXT;
    }

    private static String str(JsonObject o, String k, String def) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static int intOr(JsonObject o, String k, int def) {
        try {
            return o.has(k) ? o.get(k).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static long longOr(JsonObject o, String k, long def) {
        try {
            return o.has(k) ? o.get(k).getAsLong() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }
}
