package dev.buildingmod.macro.queue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.TaskQueue;
import dev.buildingmod.macro.config.ProgramCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * V4 task queue, saved to {@code config/macrorecorder/queue.json} after every change so it survives
 * restarts and crashes. Each entry is a full program (same JSON as the library, via {@link ProgramCodec}),
 * so its placements and repetitions are kept even if the library copy changes later.
 *
 * {@link #current()} is the program last handed out by {@link #poll()}: what the executor is running.
 * It is persisted too, so after a restart the screen still shows what was running.
 */
public final class FileTaskQueue implements TaskQueue {
    static final int FORMAT = 1;
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private final Path file;
    private final List<MacroProgram> items = new ArrayList<>();
    private MacroProgram current;

    public FileTaskQueue(Path file) {
        this.file = file;
    }

    @Override
    public synchronized void add(MacroProgram program) {
        if (program == null) return;
        items.add(program);
        persist();
    }

    @Override
    public synchronized List<MacroProgram> list() {
        return List.copyOf(items);
    }

    @Override
    public synchronized void remove(int index) {
        if (index < 0 || index >= items.size()) return;
        items.remove(index);
        persist();
    }

    @Override
    public synchronized void move(int from, int to) {
        if (from < 0 || from >= items.size()) return;
        int target = Math.max(0, Math.min(items.size() - 1, to));
        if (target == from) return;
        items.add(target, items.remove(from));
        persist();
    }

    @Override
    public synchronized MacroProgram poll() {
        // Empty: keep the last task as current, so the screen can say "Last: ... ✔ finished" after the
        // queue ran out (QueueInit forgets it when something not from the queue starts).
        if (items.isEmpty()) return null;
        current = items.remove(0);
        persist();
        return current;
    }

    /** Replace an entry (e.g. new repetitions) without changing its position. */
    public synchronized void set(int index, MacroProgram program) {
        if (index < 0 || index >= items.size() || program == null) return;
        items.set(index, program);
        persist();
    }

    public synchronized void clear() {
        items.clear();
        persist();
    }

    /** Program last returned by poll(), or null. */
    public synchronized MacroProgram current() {
        return current;
    }

    /** Forget the current program (e.g. it finished and nothing new was polled). */
    public synchronized void clearCurrent() {
        if (current == null) return;
        current = null;
        persist();
    }

    public synchronized int size() {
        return items.size();
    }

    // ---- persistence ----

    public synchronized void load() throws IOException {
        items.clear();
        current = null;
        if (!Files.exists(file)) return;
        String json = Files.readString(file, StandardCharsets.UTF_8);
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            int format = root.has("format") ? root.get("format").getAsInt() : FORMAT;
            if (format > FORMAT) throw new IOException("queue.json is from a newer mod version (format " + format + ")");
            if (root.has("current") && root.get("current").isJsonObject()) {
                current = ProgramCodec.decode(root.get("current").toString());
            }
            if (root.has("items")) {
                for (JsonElement e : root.getAsJsonArray("items")) {
                    try {
                        items.add(ProgramCodec.decode(e.toString()));
                    } catch (RuntimeException bad) {
                        LOG.warn("Skipping a queue entry that could not be read", bad);
                    }
                }
            }
        } catch (RuntimeException ex) {
            throw new IOException("queue.json is not valid: " + ex.getMessage(), ex);
        }
    }

    static String encode(List<MacroProgram> items, MacroProgram current) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        if (current != null) root.add("current", JsonParser.parseString(ProgramCodec.encode(current)));
        JsonArray arr = new JsonArray();
        for (MacroProgram p : items) arr.add(JsonParser.parseString(ProgramCodec.encode(p)));
        root.add("items", arr);
        return root.toString();
    }

    private void persist() {
        try {
            write(file, encode(items, current));
        } catch (IOException | RuntimeException e) {
            LOG.error("Could not save the task queue to {}", file, e);
        }
    }

    private static void write(Path file, String content) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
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
