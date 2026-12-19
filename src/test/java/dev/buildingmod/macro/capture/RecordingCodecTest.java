package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordingCodecTest {
    static final List<String> KEYS = List.of("key.forward", "key.jump", "key.attack", "key.use", "key.hotbar.1");

    static Frame frame(float yaw, float pitch, int slot, String downBits, int... clicks) {
        boolean[] down = new boolean[KEYS.size()];
        for (int i = 0; i < downBits.length(); i++) down[i] = downBits.charAt(i) == '1';
        int[] c = clicks.length == 0 ? new int[KEYS.size()] : clicks;
        return new Frame(yaw, pitch, slot, down, c);
    }

    static Recording sample() {
        List<Frame> f = new ArrayList<>();
        f.add(frame(12.345678f, -3.5f, 0, "00000"));
        f.add(frame(12.345678f, -3.5f, 0, "10000"));
        f.add(frame(12.345678f, -3.5f, 0, "10000"));
        f.add(frame(12.345678f, -3.5f, 0, "10000"));
        f.add(frame(90.1f, 45f, 4, "11101", 0, 1, 2, 0, 1));
        f.add(frame(-179.99f, 89.9f, 8, "00001"));
        return new Recording("my macro", 1765581600000L, KEYS, f, 12.5, 64.0, -3.25);
    }

    static String write(Recording r) throws IOException {
        StringWriter w = new StringWriter();
        RecordingCodec.write(r, w);
        return w.toString();
    }

    static Recording read(String s) throws IOException {
        return RecordingCodec.read(new StringReader(s), "fallback");
    }

    static void assertSame(Recording a, Recording b) {
        assertEquals(a.name(), b.name());
        assertEquals(a.createdAtMillis(), b.createdAtMillis());
        assertEquals(a.keyIds(), b.keyIds());
        assertEquals(a.startX(), b.startX());
        assertEquals(a.startY(), b.startY());
        assertEquals(a.startZ(), b.startZ());
        assertEquals(a.ticks(), b.ticks());
        for (int i = 0; i < a.ticks(); i++) {
            assertTrue(RecordingCodec.sameFrame(a.frames().get(i), b.frames().get(i)), "frame " + i);
        }
    }

    @Test
    void roundTripIsExact() throws IOException {
        Recording r = sample();
        assertSame(r, read(write(r)));
    }

    @Test
    void identicalTicksAreRunLengthEncoded() throws IOException {
        String s = write(sample());
        assertTrue(s.contains(" x3\n"), s);
        assertEquals(6 + 4, s.split("\n").length, s); // 6 header lines + 4 frame lines (3 ticks merged)
    }

    @Test
    void headerFormat() throws IOException {
        String[] lines = write(sample()).split("\n");
        assertEquals("macrorecorder 2", lines[0]);
        assertEquals("name my macro", lines[1]);
        assertEquals("keys key.forward key.jump key.attack key.use key.hotbar.1", lines[4]);
        assertEquals("frames 6", lines[5]);
        assertEquals("90.1 45.0 4 17 0,1,2,0,1", lines[8]);
    }

    @Test
    void emptyRecording() throws IOException {
        Recording r = new Recording("e", 0, List.of(), List.of(), 0, 0, 0);
        assertSame(r, read(write(r)));
    }

    @Test
    void manyKeysUseLongHex() throws IOException {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 70; i++) keys.add("key.k" + i);
        boolean[] down = new boolean[70];
        down[0] = down[33] = down[69] = true;
        Recording r = new Recording("big", 1, keys, List.of(new Frame(0, 0, 1, down, new int[70])), 0, 0, 0);
        Recording back = read(write(r));
        assertArrayEquals(down, back.frames().get(0).down());
    }

    @Test
    void hexHelpers() {
        boolean[] d = {true, false, false, false, true};
        assertEquals("11", RecordingCodec.downToHex(d));
        assertArrayEquals(d, RecordingCodec.hexToDown("11", 5));
        assertEquals("0", RecordingCodec.downToHex(new boolean[3]));
        assertThrows(NumberFormatException.class, () -> RecordingCodec.hexToDown("40", 5)); // bit 6 > 5 keys
    }

    @Test
    void readsPrototypeV1File() throws IOException {
        StringBuilder sb = new StringBuilder("macrorecorder v1\n");
        int n = RecordingCodec.V1_KEYS.size();
        sb.append("10.0 20.0");
        for (int i = 0; i < n; i++) sb.append(i == 0 ? " 1 0" : i == 7 ? " 0 2" : " 0 0");
        sb.append('\n');
        Recording r = read(sb.toString());
        assertEquals("fallback", r.name());
        assertEquals(RecordingCodec.V1_KEYS, r.keyIds());
        assertEquals(1, r.ticks());
        Frame f = r.frames().get(0);
        assertEquals(10f, f.yaw());
        assertEquals(20f, f.pitch());
        assertEquals(-1, f.hotbarSlot());
        assertTrue(f.down()[0]);
        assertEquals(2, f.clicks()[7]);
    }

    @Test
    void truncatedFileIsRejected() throws IOException {
        String s = write(sample());
        String cut = s.substring(0, s.lastIndexOf("\n", s.length() - 2) + 1);
        IOException e = assertThrows(IOException.class, () -> read(cut));
        assertTrue(e.getMessage().contains("truncated"), e.getMessage());
    }

    @Test
    void garbageIsRejected() {
        assertThrows(IOException.class, () -> read(""));
        assertThrows(IOException.class, () -> read("hello\n"));
        assertThrows(IOException.class, () -> read("macrorecorder 2\nkeys a\nframes x\n"));
        assertThrows(IOException.class, () -> read("macrorecorder 2\nkeys a\nframes 1\n1 2 3\n"));
        assertThrows(IOException.class, () -> read("macrorecorder 2\nkeys a\nframes 1\n1 2 0 0 - x5\n"));
        assertThrows(IOException.class, () -> read("macrorecorder 2\nkeys a\nframes 1\n1 2 0 zz -\n"));
    }

    @Test
    void unknownHeaderFieldsAreIgnored() throws IOException {
        Recording r = read("macrorecorder 2\nname n\nfuture stuff\nkeys a b\nframes 2\n1.0 2.0 3 2 0,1 x2\n");
        assertEquals(2, r.ticks());
        assertTrue(r.frames().get(1).down()[1]);
        assertEquals(1, r.frames().get(1).clicks()[1]);
    }

    @Test
    void newlineInNameDoesNotBreakFile() throws IOException {
        Recording r = new Recording("a\nkeys evil", 0, KEYS, List.of(), 0, 0, 0);
        assertEquals("a keys evil", read(write(r)).name());
    }
}
