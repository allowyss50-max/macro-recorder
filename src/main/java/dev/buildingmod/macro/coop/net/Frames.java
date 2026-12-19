package dev.buildingmod.macro.coop.net;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Length-prefixed UTF-8 frames: 4-byte big-endian length, then the JSON text. */
final class Frames {
    private Frames() {}

    /** Programs can be large (thousands of actions) but never this large. */
    static final int MAX_FRAME = 32 * 1024 * 1024;

    static byte[] encode(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    static void write(DataOutputStream out, byte[] payload) throws IOException {
        if (payload.length > MAX_FRAME) throw new IOException("frame too large: " + payload.length);
        out.writeInt(payload.length);
        out.write(payload);
    }

    static String read(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > MAX_FRAME) throw new IOException("bad frame length " + len);
        byte[] buf = new byte[len];
        in.readFully(buf);
        return new String(buf, StandardCharsets.UTF_8);
    }
}
