package dev.buildingmod.macro.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ShareFileTest {
    private static final String PROGRAM = "{\"format\":1,\"name\":\"tower\",\"repetitions\":3,\"segments\":[],\"placements\":[]}";

    @Test
    void writeThenReadKeepsHeaderAndProgram() throws IOException {
        byte[] data = ShareFile.write(new ShareFile.Info("tower", "Alex", 1234L, 120, 300, 95), PROGRAM);
        assertEquals(0x1f, data[0] & 0xFF, "gzip magic");
        ShareFile.Contents c = ShareFile.read(data);
        assertEquals("tower", c.info().name());
        assertEquals("Alex", c.info().author());
        assertEquals(1234L, c.info().createdAtMillis());
        assertEquals(120, c.info().blocks());
        assertEquals(300, c.info().steps());
        assertEquals(95, c.info().seconds());
        assertEquals(com.google.gson.JsonParser.parseString(PROGRAM), com.google.gson.JsonParser.parseString(c.programJson()));
    }

    @Test
    void readsOldPlainJsonExports() throws IOException {
        ShareFile.Contents c = ShareFile.read(PROGRAM.getBytes(StandardCharsets.UTF_8));
        assertEquals("tower", c.info().name());
        assertEquals(-1, c.info().blocks());
        assertEquals(PROGRAM, c.programJson());
    }

    @Test
    void rejectsGarbageWithPlainWords() {
        IOException e = assertThrows(IOException.class, () -> ShareFile.read("hello {".getBytes(StandardCharsets.UTF_8)));
        assertTrue(e.getMessage().contains("not a recording"));
        assertThrows(IOException.class, () -> ShareFile.read("[1,2]".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> ShareFile.read("{\"x\":1}".getBytes(StandardCharsets.UTF_8)));
        // gzip header but broken body
        assertThrows(IOException.class, () -> ShareFile.read(new byte[] {0x1f, (byte) 0x8b, 1, 2, 3}));
    }

    @Test
    void rejectsNewerFormat() {
        String json = "{\"mcmacro\":99,\"name\":\"x\",\"program\":" + PROGRAM + "}";
        IOException e = assertThrows(IOException.class, () -> ShareFile.read(json.getBytes(StandardCharsets.UTF_8)));
        assertTrue(e.getMessage().contains("newer"));
    }

    @Test
    void fileNameIsSafe() {
        assertEquals("My Tower_.mcmacro", ShareFile.fileName("My Tower!"));
        assertEquals("unnamed.mcmacro", ShareFile.fileName(" "));
        assertFalse(ShareFile.fileName("../../evil").contains("/"));
    }

    @Test
    void eventsTravelWithTheFileAndOldFilesHaveNone() throws IOException {
        ShareFile.Info info = new ShareFile.Info("tower", "Alex", 1234L, 1, 2, 3);
        String events = "macroevents 1\nPLACE 3 1 1 2 minecraft:cobblestone UP\n";
        assertEquals(events, ShareFile.read(ShareFile.write(info, PROGRAM, events)).eventsText());
        assertNull(ShareFile.read(ShareFile.write(info, PROGRAM)).eventsText());
        assertNull(ShareFile.read(PROGRAM.getBytes(StandardCharsets.UTF_8)).eventsText());
    }
}
