package dev.buildingmod.macro.api;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Capture thread owns the implementation. Directory: config/macrorecorder/recordings, atomic writes. */
public interface RecordingStore {
    Path save(Recording recording) throws IOException;
    Optional<Recording> load(String name) throws IOException;
    Optional<Recording> loadLatest() throws IOException;
    List<String> list() throws IOException;
}
