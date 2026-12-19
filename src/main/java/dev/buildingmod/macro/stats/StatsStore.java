package dev.buildingmod.macro.stats;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * X6: past builds, newest first, in config/macrorecorder/build_stats.json (at most {@link #MAX} kept).
 * Pure Java (a Path in, no Minecraft), so it is tested in JUnit.
 */
public final class StatsStore {
    public static final int MAX = 100;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final List<BuildStats> builds = new ArrayList<>();

    public StatsStore(Path file) {
        this.file = file;
    }

    /** Loads the file; builds left RUNNING by a closed or crashed game become INTERRUPTED. */
    public synchronized void load() {
        builds.clear();
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            List<BuildStats> l = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeToken<List<BuildStats>>() {}.getType());
            if (l == null) return;
            for (BuildStats s : l) {
                if (s == null) continue;
                if (s.result == null || s.result == BuildStats.Result.RUNNING) s.result = BuildStats.Result.INTERRUPTED;
                if (s.placedById == null) s.placedById = new java.util.LinkedHashMap<>();
                if (s.reason == null) s.reason = "";
                if (s.name == null) s.name = "(no name)";
                builds.add(s);
            }
        } catch (IOException | JsonParseException e) {
            // a broken file: start empty rather than crash; the next save replaces it
        }
    }

    public synchronized List<BuildStats> all() {
        return List.copyOf(builds);
    }

    /** Puts s first (or moves it there if already stored) and trims to MAX. */
    public synchronized void upsert(BuildStats s) {
        builds.removeIf(b -> b == s);
        builds.add(0, s);
        while (builds.size() > MAX) builds.remove(builds.size() - 1);
    }

    public synchronized void remove(BuildStats s) {
        builds.removeIf(b -> b == s);
    }

    public synchronized void clear() {
        builds.clear();
    }

    /**
     * The build to continue after "Continue build": the newest one with this name that did not finish,
     * started less than maxAgeMs ago. null = start a new entry.
     */
    public synchronized BuildStats resumable(String name, long now, long maxAgeMs) {
        for (BuildStats b : builds) {
            if (!b.name.equals(name)) continue;
            if (b.result == BuildStats.Result.FINISHED) return null;
            return now - b.startedAt <= maxAgeMs ? b : null;
        }
        return null;
    }

    public synchronized void save() throws IOException {
        if (file == null) return;
        String json = GSON.toJson(builds);
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
