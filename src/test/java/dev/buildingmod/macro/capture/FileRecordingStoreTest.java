package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Recording;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileRecordingStoreTest {
    @TempDir
    Path root;

    static Recording named(String name) {
        Recording r = RecordingCodecTest.sample();
        return new Recording(name, r.createdAtMillis(), r.keyIds(), r.frames(), r.startX(), r.startY(), r.startZ());
    }

    @Test
    void emptyStore() throws IOException {
        FileRecordingStore s = new FileRecordingStore(root);
        assertTrue(s.list().isEmpty());
        assertTrue(s.loadLatest().isEmpty());
        assertTrue(s.load("nope").isEmpty());
    }

    @Test
    void saveLoadListLatest() throws IOException {
        FileRecordingStore s = new FileRecordingStore(root);
        Recording a = named("first");
        Recording b = named("second");
        Path pa = s.save(a);
        Path pb = s.save(b);
        assertEquals(root.resolve("recordings").resolve("first.txt"), pa);
        Files.setLastModifiedTime(pa, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(pb, FileTime.fromMillis(2000));

        assertEquals(List.of("second", "first"), s.list());
        RecordingCodecTest.assertSame(b, s.loadLatest().orElseThrow());
        RecordingCodecTest.assertSame(a, s.load("first").orElseThrow());
        // no temp files left behind
        try (var files = Files.list(s.dir())) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void overwriteReplacesFile() throws IOException {
        FileRecordingStore s = new FileRecordingStore(root);
        s.save(named("x"));
        Recording empty = new Recording("x", 5, List.of(), List.of(), 0, 0, 0);
        s.save(empty);
        assertEquals(0, s.load("x").orElseThrow().ticks());
        assertEquals(List.of("x"), s.list());
    }

    @Test
    void unsafeNamesAreSanitized() throws IOException {
        FileRecordingStore s = new FileRecordingStore(root);
        Path p = s.save(named("../../evil name/:*"));
        assertEquals(s.dir(), p.getParent());
        assertEquals("_.._evil_name___.txt", FileRecordingStore.fileName("../../evil name/:*"));
        assertEquals("recording.txt", FileRecordingStore.fileName("..."));
        assertTrue(s.load("../../evil name/:*").isPresent());
    }

    @Test
    void fallsBackToPrototypeFile() throws IOException {
        Files.writeString(root.resolve("macro.txt"), "macrorecorder v1\n1.0 2.0\n");
        Recording r = new FileRecordingStore(root).loadLatest().orElseThrow();
        assertEquals("macro", r.name());
        assertEquals(1, r.ticks());
    }

    @Test
    void corruptFileGivesIOException() throws IOException {
        FileRecordingStore s = new FileRecordingStore(root);
        Files.createDirectories(s.dir());
        Files.writeString(s.dir().resolve("bad.txt"), "not a macro\n");
        assertThrows(IOException.class, () -> s.load("bad"));
    }
}
