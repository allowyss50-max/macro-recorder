package dev.buildingmod.macro.api.modules;

import dev.buildingmod.macro.api.action.MacroProgram;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** W4 library: every program is saved (config/macrorecorder/library/) and survives restarts. */
public interface MacroLibrary {
    List<String> names() throws IOException;
    Optional<MacroProgram> load(String name) throws IOException;
    void save(MacroProgram program) throws IOException;
    void delete(String name) throws IOException;
    void exportTo(String name, Path file) throws IOException;
    MacroProgram importFrom(Path file) throws IOException;
}
