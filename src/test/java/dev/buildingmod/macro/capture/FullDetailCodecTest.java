package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Full-detail frames (camera samples, position, flags) in the text format; old files and old readers. */
class FullDetailCodecTest {
    static final List<String> KEYS = RecordingCodecTest.KEYS;

    static Frame detailed(float yaw, double x, int flags, float... look) {
        return new Frame(yaw, -2.5f, 1, new boolean[KEYS.size()], new int[KEYS.size()],
                look.length == 0 ? null : look, new double[]{x, 64.0, -7.125}, flags);
    }

    static Recording sample() {
        List<Frame> f = new ArrayList<>();
        f.add(detailed(0f, 10.5, Frame.ON_GROUND));
        f.add(detailed(0f, 10.5, Frame.ON_GROUND)); // standing still: merges into x2
        f.add(detailed(0f, 10.6234, Frame.ON_GROUND | Frame.SNEAKING, 0.125f, 3.5f, -2.5f, 0.5f, 9.25f, -1f));
        f.add(detailed(12f, 10.75, Frame.FLYING | Frame.CREATIVE | Frame.SPRINTING));
        f.add(new Frame(12f, 0f, 2, new boolean[KEYS.size()], new int[KEYS.size()])); // no detail at all
        return new Recording("detail", 5L, KEYS, f, 10.5, 64, -7.125);
    }

    @Test
    void roundTrip() throws IOException {
        Recording r = sample();
        String text = RecordingCodecTest.write(r);
        assertTrue(text.startsWith("macrorecorder 2\n"), "header unchanged so older versions still open it");
        Recording back = RecordingCodecTest.read(text);
        RecordingCodecTest.assertSame(r, back);
        Frame turned = back.frames().get(2);
        assertEquals(2, turned.lookCount());
        assertArrayEquals(new float[]{0.125f, 3.5f, -2.5f, 0.5f, 9.25f, -1f}, turned.look(), 1e-6f);
        assertTrue(turned.is(Frame.SNEAKING));
        assertEquals(10.6234, turned.pos()[0], 1e-9);
        assertTrue(back.frames().get(3).is(Frame.FLYING));
        assertTrue(back.frames().get(3).is(Frame.CREATIVE));
        assertFalse(back.frames().get(4).hasPos());
        assertFalse(back.frames().get(4).hasFlags());
    }

    @Test
    void repeatTokenStaysRightAfterClicksForOldReaders() throws IOException {
        String text = RecordingCodecTest.write(sample());
        String firstFrame = text.lines().dropWhile(l -> !l.startsWith("frames")).skip(1).findFirst().orElseThrow();
        String[] t = firstFrame.split(" +");
        assertEquals("x2", t[5], firstFrame); // old reader only looks at t[5] for the repeat
        assertTrue(t[6].startsWith("P"));
    }

    @Test
    void oldV2FileStillLoads() throws IOException {
        String old = "macrorecorder 2\nname old\ncreated 1\nstart 0.0 0.0 0.0\nkeys key.forward key.jump\nframes 3\n"
                + "1.5 2.0 0 1 - x2\n3.0 4.0 1 0 0,1\n";
        Recording r = RecordingCodecTest.read(old);
        assertEquals(3, r.ticks());
        for (Frame f : r.frames()) {
            assertEquals(0, f.lookCount());
            assertFalse(f.hasPos());
            assertEquals(Frame.UNKNOWN, f.flags());
        }
    }

    @Test
    void unknownAndBadSamplesAreIgnored() throws IOException {
        String text = "macrorecorder 2\nname n\ncreated 1\nstart 0 0 0\nkeys key.forward\nframes 1\n"
                + "1 2 0 0 - Zfuture L0.5:1:2;0.4:9:9;1.2:3:3;0.7:4:5\n";
        Frame f = RecordingCodecTest.read(text).frames().get(0);
        assertArrayEquals(new float[]{0.5f, 1f, 2f, 0.7f, 4f, 5f}, f.look(), 1e-6f);
    }

    @Test
    void numbersAreCompact() {
        assertEquals("12.5", RecordingCodec.num(12.5, 4));
        assertEquals("-3", RecordingCodec.num(-3.0, 4));
        assertEquals("0.001", RecordingCodec.num(0.001, 3));
        assertEquals("0", RecordingCodec.num(-0.00001, 3));
        assertEquals("-0.05", RecordingCodec.num(-0.05, 3));
        assertEquals("100.0001", RecordingCodec.num(100.00012, 4));
    }

    @Test
    void halfHourStaysReasonable() throws IOException {
        // 30 min at 20 tps, walking and turning the mouse every tick at 144 fps (~7 samples/tick).
        int ticks = 30 * 60 * 20;
        List<Frame> f = new ArrayList<>(ticks);
        for (int i = 0; i < ticks; i++) {
            float[] look = new float[7 * 3];
            for (int k = 0; k < 7; k++) {
                look[3 * k] = (k + 1) / 8f;
                look[3 * k + 1] = i * 0.37f + k * 0.05f;
                look[3 * k + 2] = 10f + k * 0.01f;
            }
            f.add(new Frame(i * 0.37f, 10f, 0, new boolean[KEYS.size()], new int[KEYS.size()], look,
                    new double[]{i * 0.2158, 64, -i * 0.0731}, Frame.ON_GROUND | Frame.SPRINTING));
        }
        String text = RecordingCodecTest.write(new Recording("big", 1, KEYS, f, 0, 64, 0));
        assertTrue(text.length() < 25_000_000, "size " + text.length());
    }
}
