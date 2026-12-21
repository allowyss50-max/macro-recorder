package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds the world events of the recording in progress and of the last few finished ones, and
 * stores them next to the recording file ({@code recordings/<name>.events}) so they survive a restart.
 * No game state: {@link EventRecorder} feeds it, {@link TickCapture} opens and closes it.
 */
public final class EventLog {
    private static final int KEEP_IN_MEMORY = 4;

    private final Path dir;
    private final List<CapturedEvent> current = new ArrayList<>();
    private String currentKey;
    private final Map<String, List<CapturedEvent>> finished = new LinkedHashMap<>();

    public EventLog(Path recordingsDir) {
        this.dir = recordingsDir;
    }

    static String key(String name, long createdAtMillis) {
        return name + "@" + createdAtMillis;
    }

    /** A recording started. */
    public synchronized void begin(String name, long createdAtMillis) {
        current.clear();
        currentKey = key(name, createdAtMillis);
    }

    public synchronized boolean isOpen() {
        return currentKey != null;
    }

    public synchronized void add(CapturedEvent e) {
        if (currentKey != null) current.add(e);
    }

    /** The recording stopped: keep its events in memory until {@link #eventsFor} saves them. */
    public synchronized void end() {
        if (currentKey == null) return;
        finished.put(currentKey, List.copyOf(current));
        while (finished.size() > KEEP_IN_MEMORY) finished.remove(finished.keySet().iterator().next());
        current.clear();
        currentKey = null;
    }

    /** Recording was cancelled. */
    public synchronized void discard() {
        current.clear();
        currentKey = null;
    }

    public synchronized List<CapturedEvent> currentEvents() {
        return List.copyOf(current);
    }

    /**
     * Events of {@code raw}: from memory (then also written to disk) or from the .events file.
     * Empty if none are known (e.g. a v1 recording).
     */
    public List<CapturedEvent> eventsFor(Recording raw) throws IOException {
        List<CapturedEvent> mem;
        synchronized (this) {
            mem = finished.get(key(raw.name(), raw.createdAtMillis()));
        }
        Path file = file(raw.name());
        if (mem != null) {
            save(file, mem);
            return mem;
        }
        if (!Files.isRegularFile(file)) return List.of();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return EventCodec.read(r);
        }
    }

    Path file(String recordingName) {
        return fileIn(dir, recordingName);
    }

    /** Where the events of the recording {@code recordingName} are kept in {@code recordingsDir}. */
    public static Path fileIn(Path recordingsDir, String recordingName) {
        String f = FileRecordingStore.fileName(recordingName);
        return recordingsDir.resolve(f.substring(0, f.length() - FileRecordingStore.EXT.length()) + ".events");
    }

    private static void save(Path file, List<CapturedEvent> events) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), ".saving-", ".tmp");
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                EventCodec.write(events, w);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
