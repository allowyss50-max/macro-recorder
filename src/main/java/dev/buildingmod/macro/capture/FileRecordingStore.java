package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.RecordingStore;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Stores recordings as text files ({@link RecordingCodec}) in {@code <root>/recordings/<name>.txt}.
 * Writes go to a temp file in the same folder and are then moved into place, so a crash never
 * leaves a half-written recording. No Minecraft imports: {@code root} is passed in
 * (the mod uses {@code config/macrorecorder}).
 */
public final class FileRecordingStore implements RecordingStore {
    static final String EXT = ".txt";
    /** File written by the first prototype; read by {@link #loadLatest()} when nothing newer exists. */
    static final String LEGACY_FILE = "macro.txt";

    private final Path root;
    private final Path dir;

    public FileRecordingStore(Path root) {
        this.root = root;
        this.dir = root.resolve("recordings");
    }

    public Path dir() { return dir; }

    @Override
    public Path save(Recording recording) throws IOException {
        Files.createDirectories(dir);
        Path target = dir.resolve(fileName(recording.name()));
        Path tmp = Files.createTempFile(dir, ".saving-", ".tmp");
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                RecordingCodec.write(recording, w);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            // make "latest" deterministic even within the file system's timestamp resolution
            Files.setLastModifiedTime(target, FileTime.fromMillis(System.currentTimeMillis()));
            return target;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Override
    public Optional<Recording> load(String name) throws IOException {
        Path p = dir.resolve(fileName(name));
        if (!Files.isRegularFile(p)) return Optional.empty();
        return Optional.of(read(p, name));
    }

    @Override
    public Optional<Recording> loadLatest() throws IOException {
        List<Path> files = files();
        if (!files.isEmpty()) {
            Path p = files.get(0);
            return Optional.of(read(p, baseName(p)));
        }
        Path legacy = root.resolve(LEGACY_FILE);
        if (Files.isRegularFile(legacy)) return Optional.of(read(legacy, "macro"));
        return Optional.empty();
    }

    /** Names (file names without extension), newest first. */
    @Override
    public List<String> list() throws IOException {
        List<String> names = new ArrayList<>();
        for (Path p : files()) names.add(baseName(p));
        return names;
    }

    /** Recording files, newest first. */
    private List<Path> files() throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> {
                        String n = p.getFileName().toString();
                        return n.endsWith(EXT) && !n.startsWith(".") && Files.isRegularFile(p);
                    })
                    .sorted(Comparator.comparing(FileRecordingStore::mtime).reversed()
                            .thenComparing(p -> p.getFileName().toString()))
                    .toList();
        }
    }

    private static FileTime mtime(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }

    private static Recording read(Path p, String fallbackName) throws IOException {
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            return RecordingCodec.read(r, fallbackName);
        } catch (IOException e) {
            throw new IOException("could not read " + p + ": " + e.getMessage(), e);
        }
    }

    private static String baseName(Path p) {
        String n = p.getFileName().toString();
        return n.substring(0, n.length() - EXT.length());
    }

    /** Safe file name for a recording name: letters, digits, '-', '_', '.'; never empty or hidden. */
    static String fileName(String name) {
        String s = name.strip().replaceAll("[^A-Za-z0-9._-]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        if (s.isEmpty()) s = "recording";
        if (s.length() > 100) s = s.substring(0, 100);
        return s + EXT;
    }
}
