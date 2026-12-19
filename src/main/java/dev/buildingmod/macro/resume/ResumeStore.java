package dev.buildingmod.macro.resume;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.config.ProgramCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * X2: two files in {@code config/macrorecorder/}: {@code resume.json} (small, where the build is, written
 * every couple of seconds) and {@code resume_program.json} (the whole program, written once per start).
 * Writes go to a temp file first and are then moved into place, so a crash never leaves half a file.
 */
public final class ResumeStore {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    /** What was saved: the position and the program to continue. */
    public record Saved(ResumeState state, MacroProgram program) {}

    private final Path stateFile;
    private final Path programFile;

    public ResumeStore(Path dir) {
        this.stateFile = dir.resolve("resume.json");
        this.programFile = dir.resolve("resume_program.json");
    }

    public synchronized void saveProgram(MacroProgram program) throws IOException {
        write(programFile, ProgramCodec.encode(program));
    }

    public synchronized void saveState(ResumeState state) throws IOException {
        write(stateFile, state.encode());
    }

    /** The saved build, or null if there is none (or a file is broken: then both are removed). */
    public synchronized Saved load() {
        if (!Files.exists(stateFile)) return null;
        try {
            ResumeState s = ResumeState.decode(Files.readString(stateFile, StandardCharsets.UTF_8));
            MacroProgram p = Files.exists(programFile)
                    ? ProgramCodec.decode(Files.readString(programFile, StandardCharsets.UTF_8)) : null;
            if (s != null && p != null && p.segments() != null && !p.segments().isEmpty()) return new Saved(s, p);
            LOG.warn("Saved build in {} is incomplete; forgetting it", stateFile);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not read the saved build; forgetting it", e);
        }
        clear();
        return null;
    }

    public synchronized boolean exists() {
        return Files.exists(stateFile);
    }

    public synchronized void clear() {
        try {
            Files.deleteIfExists(stateFile);
            Files.deleteIfExists(programFile);
        } catch (IOException e) {
            LOG.warn("Could not delete the saved build", e);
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
