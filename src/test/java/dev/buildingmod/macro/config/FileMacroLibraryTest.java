package dev.buildingmod.macro.config;

import dev.buildingmod.macro.api.action.MacroProgram;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileMacroLibraryTest {
    @TempDir
    Path tmp;

    @Test
    void saveListLoadDelete() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        assertEquals(List.of(), lib.names());
        lib.save(ProgramCodecTest.sample());
        assertEquals(List.of("tower"), lib.names());
        assertEquals(3, lib.load("tower").orElseThrow().repetitions());
        lib.delete("tower");
        assertTrue(lib.load("tower").isEmpty());
    }

    @Test
    void exportThenImportRenamesOnClash() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        lib.save(ProgramCodecTest.sample());
        Path out = tmp.resolve("exports/tower.json");
        lib.exportTo("tower", out);
        assertTrue(Files.exists(out));
        MacroProgram imported = lib.importFrom(out);
        assertEquals("tower (2)", imported.name());
        assertEquals("tower (2)", imported.raw().name());
        assertEquals(List.of("tower", "tower (2)"), lib.names());
    }

    @Test
    void importRejectsGarbage() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        Path bad = tmp.resolve("bad.json");
        Files.writeString(bad, "not json at all {");
        assertThrows(IOException.class, () -> lib.importFrom(bad));
    }

    @Test
    void unsafeNamesStayInsideTheFolder() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        MacroProgram p = ProgramCodec.renamed(ProgramCodecTest.sample(), "../../evil");
        lib.save(p);
        try (var s = Files.list(tmp.resolve("library"))) {
            assertEquals(1, s.count());
        }
        assertEquals(List.of("../../evil"), lib.names());
    }

    @Test
    void shareMakesOneMcmacroFileThatImportsBack() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        lib.save(ProgramCodecTest.sample());
        Path out = lib.share("tower", "Alex", tmp.resolve("shared"));
        assertEquals("tower.mcmacro", out.getFileName().toString());
        ShareFile.Info info = FileMacroLibrary.peek(out);
        assertEquals("tower", info.name());
        assertEquals("Alex", info.author());
        assertEquals(1, info.blocks());

        FileMacroLibrary friend = new FileMacroLibrary(tmp.resolve("friend"));
        MacroProgram p = friend.importFrom(out);
        assertEquals("tower", p.name());
        assertEquals(3, p.repetitions());
        assertEquals(ProgramCodec.encode(ProgramCodecTest.sample()), ProgramCodec.encode(p));
        assertTrue(friend.has("tower"));
    }

    @Test
    void oldJsonExportsStillImport() throws IOException {
        FileMacroLibrary lib = new FileMacroLibrary(tmp.resolve("library"));
        lib.save(ProgramCodecTest.sample());
        Path old = tmp.resolve("exports/tower.json");
        lib.exportTo("tower", old);
        assertEquals("tower", FileMacroLibrary.peek(old).name());
        FileMacroLibrary friend = new FileMacroLibrary(tmp.resolve("friend"));
        assertEquals("tower", friend.importFrom(old).name());
    }
}
