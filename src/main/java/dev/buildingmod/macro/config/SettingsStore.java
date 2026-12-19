package dev.buildingmod.macro.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.buildingmod.macro.api.Settings;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads/saves every public static field of {@link Settings} to settings.json by field name.
 * New fields in Settings are picked up automatically; unknown or broken keys are ignored so an
 * old or hand-edited file never stops the game from starting.
 */
public final class SettingsStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private SettingsStore() {}

    /** All editable fields of Settings, in declaration order. */
    public static List<Field> fields() {
        List<Field> out = new ArrayList<>();
        for (Field f : Settings.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isPublic(m) && Modifier.isStatic(m) && !Modifier.isFinal(m) && isSupported(f.getType())) {
                out.add(f);
            }
        }
        return out;
    }

    static boolean isSupported(Class<?> t) {
        return t == int.class || t == double.class || t == boolean.class || t == String.class
                || t == long.class || t == float.class;
    }

    public static JsonObject toJson() {
        JsonObject o = new JsonObject();
        for (Field f : fields()) {
            try {
                Object v = f.get(null);
                if (v instanceof Boolean b) o.addProperty(f.getName(), b);
                else if (v instanceof Number n) o.addProperty(f.getName(), n);
                else if (v != null) o.addProperty(f.getName(), v.toString());
            } catch (IllegalAccessException ignored) {
            }
        }
        return o;
    }

    /** Applies known keys from json; returns how many fields were set. */
    public static int fromJson(JsonObject o) {
        int set = 0;
        for (Field f : fields()) {
            JsonElement e = o.get(f.getName());
            if (e == null || !e.isJsonPrimitive()) continue;
            try {
                setFromString(f, e.getAsString());
                set++;
            } catch (RuntimeException | IllegalAccessException ignored) {
                // keep the default for a broken value
            }
        }
        return set;
    }

    /** Parses text for the field's type and sets it. Throws NumberFormatException on bad input. */
    /** Throws (like {@link #setFromString}) if text is not a valid value for f, without changing anything. */
    public static void check(Field f, String text) {
        Class<?> t = f.getType();
        String s = text.trim();
        if (t == int.class) Integer.parseInt(s);
        else if (t == long.class) Long.parseLong(s);
        else if (t == double.class) Double.parseDouble(s);
        else if (t == float.class) Float.parseFloat(s);
        else if (t == boolean.class && !s.equalsIgnoreCase("true") && !s.equalsIgnoreCase("false")) {
            throw new IllegalArgumentException(s);
        }
    }

    public static void setFromString(Field f, String text) throws IllegalAccessException {
        Class<?> t = f.getType();
        String s = text.trim();
        if (t == int.class) f.setInt(null, Integer.parseInt(s));
        else if (t == long.class) f.setLong(null, Long.parseLong(s));
        else if (t == double.class) f.setDouble(null, Double.parseDouble(s));
        else if (t == float.class) f.setFloat(null, Float.parseFloat(s));
        else if (t == boolean.class) {
            if (!s.equalsIgnoreCase("true") && !s.equalsIgnoreCase("false")) throw new IllegalArgumentException(s);
            f.setBoolean(null, Boolean.parseBoolean(s));
        } else if (t == String.class) f.set(null, text);
    }

    public static void load(Path file) throws IOException {
        if (!Files.exists(file)) return;
        JsonElement e = JsonParser.parseString(Files.readString(file));
        if (e.isJsonObject()) fromJson(e.getAsJsonObject());
    }

    public static void save(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        AtomicFiles.write(file, GSON.toJson(toJson()));
    }
}
