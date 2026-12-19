package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EventCodecTest {
    static final List<CapturedEvent> SAMPLE = List.of(
            new CapturedEvent(0, "POSITION", new BlockPos(1, -60, 3), null, "", "minecraft:overworld", -1, -1),
            new CapturedEvent(4, "PLACE", new BlockPos(-5, 70, 9), Direction.NORTH, "minecraft:cobblestone", "", -1, -1),
            new CapturedEvent(9, "COMMAND", null, null, "", "msg bob tab\there\nnew \\line", -1, -1),
            new CapturedEvent(12, "GUI_CLICK", null, null, "minecraft:diamond", "PICKUP Shop", 13, 1));

    @Test
    void roundTrip() throws IOException {
        StringWriter w = new StringWriter();
        EventCodec.write(SAMPLE, w);
        assertEquals(SAMPLE, EventCodec.read(new StringReader(w.toString())));
        assertEquals(1 + SAMPLE.size(), w.toString().split("\n").length);
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IOException.class, () -> EventCodec.read(new StringReader("")));
        assertThrows(IOException.class, () -> EventCodec.read(new StringReader("macroevents 1\n1\t2\n")));
        assertThrows(IOException.class, () -> EventCodec.read(new StringReader("macroevents 1\nx\tA\t-\t-\t0\t0\t\t\n")));
        assertThrows(IOException.class, () -> EventCodec.read(new StringReader("macroevents 1\n1\tA\t-\tSIDEWAYS\t0\t0\t\t\n")));
    }

    @Test
    void eventLogKeepsFinishedRecordingAndPersistsIt(@TempDir Path dir) throws IOException {
        EventLog log = new EventLog(dir);
        log.add(SAMPLE.get(0)); // not open: ignored
        log.begin("my macro", 77);
        assertTrue(log.isOpen());
        SAMPLE.forEach(log::add);
        log.end();
        assertFalse(log.isOpen());
        Recording raw = new Recording("my macro", 77, List.of(), List.of(), 0, 0, 0);
        assertEquals(SAMPLE, log.eventsFor(raw));
        assertTrue(Files.isRegularFile(dir.resolve("my_macro.events")));
        // a fresh log (after restart) reads the file
        assertEquals(SAMPLE, new EventLog(dir).eventsFor(raw));
        // unknown recording
        assertEquals(List.of(), new EventLog(dir).eventsFor(new Recording("other", 1, List.of(), List.of(), 0, 0, 0)));
    }

    @Test
    void discardDropsEvents(@TempDir Path dir) throws IOException {
        EventLog log = new EventLog(dir);
        log.begin("x", 1);
        log.add(SAMPLE.get(1));
        log.discard();
        assertEquals(List.of(), log.eventsFor(new Recording("x", 1, List.of(), List.of(), 0, 0, 0)));
    }
}
