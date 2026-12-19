package dev.buildingmod.macro.schematic;

import java.io.BufferedInputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Minimal NBT reader (no Minecraft classes, so it is unit-tested and immune to game API renames).
 * Compounds become {@code Map<String,Object>}, lists {@code List<Object>}, arrays {@code byte[]/int[]/long[]},
 * numbers their boxed type, strings {@code String}.
 */
public final class Nbt {
    static final int MAX_DEPTH = 512;
    /** Refuse absurd array/list sizes from corrupt files instead of running out of memory. */
    static final int MAX_LENGTH = 1 << 28;

    private Nbt() {}

    /** Reads a (usually gzipped) NBT file; returns the root compound. */
    public static Map<String, Object> read(InputStream raw) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw);
        in.mark(2);
        int b1 = in.read(), b2 = in.read();
        in.reset();
        InputStream src = (b1 == 0x1f && b2 == 0x8b) ? new GZIPInputStream(in) : in;
        DataInputStream d = new DataInputStream(src);
        int type = d.readByte();
        if (type != 10) throw new IOException("NBT root is not a compound (type " + type + ")");
        d.readUTF(); // root name
        return compound(d, 0);
    }

    private static Map<String, Object> compound(DataInput d, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("NBT nested too deep");
        Map<String, Object> m = new LinkedHashMap<>();
        while (true) {
            int type = d.readByte();
            if (type == 0) return m;
            String name = d.readUTF();
            m.put(name, payload(d, type, depth + 1));
        }
    }

    private static int length(DataInput d) throws IOException {
        int n = d.readInt();
        if (n < 0 || n > MAX_LENGTH) throw new IOException("bad NBT length " + n);
        return n;
    }

    private static Object payload(DataInput d, int type, int depth) throws IOException {
        switch (type) {
            case 1: return d.readByte();
            case 2: return d.readShort();
            case 3: return d.readInt();
            case 4: return d.readLong();
            case 5: return d.readFloat();
            case 6: return d.readDouble();
            case 7: {
                byte[] a = new byte[length(d)];
                d.readFully(a);
                return a;
            }
            case 8: return d.readUTF();
            case 9: {
                int elem = d.readByte();
                int n = length(d);
                List<Object> l = new ArrayList<>(Math.min(n, 1 << 16));
                for (int i = 0; i < n; i++) l.add(payload(d, elem, depth + 1));
                return l;
            }
            case 10: return compound(d, depth);
            case 11: {
                int[] a = new int[length(d)];
                for (int i = 0; i < a.length; i++) a[i] = d.readInt();
                return a;
            }
            case 12: {
                long[] a = new long[length(d)];
                for (int i = 0; i < a.length; i++) a[i] = d.readLong();
                return a;
            }
            default: throw new IOException("unknown NBT tag type " + type);
        }
    }

    // ---- typed access helpers ----

    @SuppressWarnings("unchecked")
    static Map<String, Object> compound(Map<String, Object> m, String key) throws IOException {
        Object o = m.get(key);
        if (o instanceof Map<?, ?> c) return (Map<String, Object>) c;
        throw new IOException("missing compound '" + key + "'");
    }

    static int integer(Map<String, Object> m, String key) throws IOException {
        Object o = m.get(key);
        if (o instanceof Number n) return n.intValue();
        throw new IOException("missing number '" + key + "'");
    }

    static String string(Map<String, Object> m, String key, String fallback) {
        return m.get(key) instanceof String s ? s : fallback;
    }
}
