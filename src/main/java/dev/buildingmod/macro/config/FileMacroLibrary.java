package dev.buildingmod.macro.config;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.modules.MacroLibrary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Library of saved programs: one JSON file per program in config/macrorecorder/library/.
 * Exports are the same JSON, so an export can be imported on any computer. X8: {@link #share} writes the
 * one-file {@code .mcmacro} format ({@link ShareFile}); {@link #importFrom} reads both.
 */
public final class FileMacroLibrary implements MacroLibrary {
    private static final String EXT = ".json";
    private final Path dir;
    /** Where recordings keep their world events ({@code <name>.events}); null = shares go without them. */
    private final Path eventsDir;

    public FileMacroLibrary(Path dir) {
        this(dir, null);
    }

    public FileMacroLibrary(Path dir, Path eventsDir) {
        this.dir = dir;
        this.eventsDir = eventsDir;
    }

    public Path dir() {
        return dir;
    }

    private Path file(String name) {
        return dir.resolve(AtomicFiles.safeName(name) + EXT);
    }

    @Override
    public List<String> names() throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        List<String> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String f = p.getFileName().toString();
                if (Files.isRegularFile(p) && f.endsWith(EXT)) {
                    try {
                        out.add(ProgramCodec.decode(Files.readString(p, StandardCharsets.UTF_8)).name());
                    } catch (RuntimeException e) {
                        // Unreadable file: skip it rather than hiding the whole library.
                    }
                }
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    @Override
    public Optional<MacroProgram> load(String name) throws IOException {
        Path f = file(name);
        if (!Files.exists(f)) return Optional.empty();
        try {
            return Optional.of(ProgramCodec.decode(Files.readString(f, StandardCharsets.UTF_8)));
        } catch (RuntimeException e) {
            throw new IOException("Could not read " + f.getFileName() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void save(MacroProgram program) throws IOException {
        AtomicFiles.write(file(program.name()), ProgramCodec.encode(program));
    }

    @Override
    public void delete(String name) throws IOException {
        Files.deleteIfExists(file(name));
    }

    /** A file ending in .mcmacro gets the shareable format (author unknown); anything else the plain JSON. */
    @Override
    public void exportTo(String name, Path file) throws IOException {
        MacroProgram p = load(name).orElseThrow(() -> new IOException("No program named " + name));
        if (file.getFileName().toString().toLowerCase().endsWith(ShareFile.EXT)) {
            AtomicFiles.write(file, ShareFile.write(info(p, ""), ProgramCodec.encode(p), eventsText(p)));
        } else {
            AtomicFiles.write(file, ProgramCodec.encode(p));
        }
    }

    /**
     * X8: writes {@code <dir>/<name>.mcmacro} (one file a friend can import) and returns its path.
     * An older share of the same recording is replaced.
     */
    public Path share(String name, String author, Path dir) throws IOException {
        MacroProgram p = load(name).orElseThrow(() -> new IOException("No recording named " + name));
        Path out = dir.resolve(ShareFile.fileName(p.name()));
        AtomicFiles.write(out, ShareFile.write(info(p, author), ProgramCodec.encode(p), eventsText(p)));
        return out;
    }

    /** The recording's .events file as text, or null (no raw recording, no events dir, no file). */
    String eventsText(MacroProgram p) {
        if (eventsDir == null || p.raw() == null) return null;
        Path f = dev.buildingmod.macro.capture.EventLog.fileIn(eventsDir, p.raw().name());
        try {
            return Files.isRegularFile(f) ? Files.readString(f, StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null; // share without them: playback still works, only less exact
        }
    }

    /** True if the program's recording has its world events on this computer (see {@link #eventsText}). */
    public boolean hasEvents(MacroProgram p) {
        return eventsText(p) != null;
    }

    /** Header of a .mcmacro / old .json file for the Import screen (name, author, size), without saving it. */
    public static ShareFile.Info peek(Path file) throws IOException {
        return ShareFile.read(Files.readAllBytes(file)).info();
    }

    /** True if the library already holds a recording with this exact name. */
    public boolean has(String name) {
        return name != null && Files.exists(file(name));
    }

    static ShareFile.Info info(MacroProgram p, String author) {
        int blocks = 0, steps = 0;
        if (p.segments() != null) {
            for (Segment s : p.segments()) {
                if (s.actions() == null) continue;
                steps += s.actions().size();
                for (MacroAction a : s.actions()) if (a instanceof MacroAction.PlaceBlock) blocks++;
            }
        }
        int seconds = p.raw() == null ? -1 : p.raw().ticks() / 20;
        long created = p.raw() == null ? System.currentTimeMillis() : p.raw().createdAtMillis();
        return new ShareFile.Info(p.name(), author == null ? "" : author, created, blocks, steps, seconds);
    }

    /** Reads an exported file and saves it in the library; renames to "name (2)" if the name is taken. */
    @Override
    public MacroProgram importFrom(Path file) throws IOException {
        MacroProgram p;
        ShareFile.Contents c;
        try {
            c = ShareFile.read(Files.readAllBytes(file));
            p = ProgramCodec.decode(c.programJson());
        } catch (IOException e) {
            throw new IOException(file.getFileName() + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IOException(file.getFileName() + ": the file is damaged (" + e.getMessage() + ")", e);
        }
        String name = freeName(p.name());
        if (!name.equals(p.name())) p = ProgramCodec.renamed(p, name);
        // The world events go next to the recordings under the (maybe new) name, so the imported copy
        // aims and refills like the original. Without them it still plays, just less exactly.
        if (eventsDir != null && p.raw() != null) {
            Path ev = dev.buildingmod.macro.capture.EventLog.fileIn(eventsDir, p.raw().name());
            if (c.eventsText() != null) AtomicFiles.write(ev, c.eventsText().getBytes(StandardCharsets.UTF_8));
        }
        save(p);
        return p;
    }

    /**
     * name, or "name (2)", "name (3)"… whichever has no file yet: no library file and no events of a
     * recording of that name, so an import never mixes with another recording's events.
     */
    public String freeName(String name) {
        String base = name == null || name.isBlank() ? "unnamed" : name.trim();
        if (!taken(base)) return base;
        for (int i = 2; ; i++) {
            String n = base + " (" + i + ")";
            if (!taken(n)) return n;
        }
    }

    private boolean taken(String name) {
        if (Files.exists(file(name))) return true;
        return eventsDir != null && Files.exists(dev.buildingmod.macro.capture.EventLog.fileIn(eventsDir, name));
    }
}
