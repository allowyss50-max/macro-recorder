package dev.buildingmod.macro.materials;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Last-seen contents of containers, key "dimension|x|y|z" -> item id -> count. Every opened container is
 * remembered for this session; only source chests (keep predicate) are written to chest_contents.json,
 * so the numbers survive a restart without the file growing forever.
 */
public final class ChestContents {
    public record Snapshot(long seenAtMillis, Map<String, Integer> items) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Map<String, Snapshot> byKey = new LinkedHashMap<>();

    public static String key(String dimension, int x, int y, int z) {
        return dimension + "|" + x + "|" + y + "|" + z;
    }

    public synchronized void put(String key, Map<String, Integer> items, long now) {
        byKey.put(key, new Snapshot(now, new HashMap<>(items)));
    }

    /** null = never seen. */
    public synchronized Snapshot get(String key) {
        return byKey.get(key);
    }

    public synchronized void load(Path file) throws IOException {
        byKey.clear();
        if (!Files.exists(file)) return;
        try {
            Map<String, Snapshot> m = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<Map<String, Snapshot>>() {}.getType());
            if (m != null) m.forEach((k, v) -> {
                if (k != null && v != null && v.items() != null) byKey.put(k, v);
            });
        } catch (JsonParseException e) {
            throw new IOException("Broken " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public synchronized void save(Path file, Predicate<String> keep) throws IOException {
        Map<String, Snapshot> out = new LinkedHashMap<>();
        byKey.forEach((k, v) -> {
            if (keep.test(k)) out.put(k, v);
        });
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "chest_contents", ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(out), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
