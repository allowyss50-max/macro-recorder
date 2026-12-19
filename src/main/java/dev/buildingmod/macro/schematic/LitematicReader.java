package dev.buildingmod.macro.schematic;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads Litematica's .litematic format (versions 4-7): gzipped NBT with Metadata and Regions; each region
 * has Position, Size (negative = extends towards minus), a BlockStatePalette and BlockStates, a long array
 * where entries of max(2, ceil(log2(palette size))) bits are packed back to back and may span two longs.
 * Index of (x, y, z) inside the region = (y * sizeZ + z) * sizeX + x.
 */
public final class LitematicReader {
    static final int MAX_VOLUME = 64_000_000;

    private LitematicReader() {}

    public static Schematic read(InputStream in, String fallbackName) throws IOException {
        Map<String, Object> root = Nbt.read(in);
        if (!(root.get("Regions") instanceof Map<?, ?>)) throw new IOException("not a .litematic file (no Regions)");
        String name = fallbackName, author = "";
        if (root.get("Metadata") instanceof Map<?, ?>) {
            Map<String, Object> meta = Nbt.compound(root, "Metadata");
            name = Nbt.string(meta, "Name", fallbackName);
            if (name.isBlank()) name = fallbackName;
            author = Nbt.string(meta, "Author", "");
        }
        Map<String, Object> regions = Nbt.compound(root, "Regions");
        List<Schematic.Region> out = new ArrayList<>();
        for (String rn : regions.keySet()) out.add(region(rn, Nbt.compound(regions, rn)));
        return new Schematic(name, author, List.copyOf(out));
    }

    @SuppressWarnings("unchecked")
    static Schematic.Region region(String name, Map<String, Object> r) throws IOException {
        Map<String, Object> pos = Nbt.compound(r, "Position");
        Map<String, Object> size = Nbt.compound(r, "Size");
        int px = Nbt.integer(pos, "x"), py = Nbt.integer(pos, "y"), pz = Nbt.integer(pos, "z");
        int sx = Nbt.integer(size, "x"), sy = Nbt.integer(size, "y"), sz = Nbt.integer(size, "z");
        int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
        long volume = (long) ax * ay * az;
        if (volume == 0) return new Schematic.Region(name, px, py, pz, ax, ay, az, List.of());
        if (volume > MAX_VOLUME) throw new IOException("region '" + name + "' is too big (" + volume + " blocks)");
        int minX = sx < 0 ? px + sx + 1 : px;
        int minY = sy < 0 ? py + sy + 1 : py;
        int minZ = sz < 0 ? pz + sz + 1 : pz;

        if (!(r.get("BlockStatePalette") instanceof List<?> paletteRaw)) throw new IOException("region '" + name + "' has no palette");
        List<String> ids = new ArrayList<>(paletteRaw.size());
        List<Map<String, String>> props = new ArrayList<>(paletteRaw.size());
        for (Object o : paletteRaw) {
            if (!(o instanceof Map<?, ?> m)) throw new IOException("bad palette entry in region '" + name + "'");
            Map<String, Object> e = (Map<String, Object>) m;
            ids.add(Nbt.string(e, "Name", "minecraft:air"));
            Map<String, String> p = new LinkedHashMap<>();
            if (e.get("Properties") instanceof Map<?, ?> pm) {
                for (Map.Entry<?, ?> pe : pm.entrySet()) p.put(String.valueOf(pe.getKey()), String.valueOf(pe.getValue()));
            }
            props.add(Map.copyOf(p));
        }
        if (!(r.get("BlockStates") instanceof long[] states)) throw new IOException("region '" + name + "' has no BlockStates");
        int bits = bitsFor(ids.size());
        if ((long) states.length * 64 < volume * bits) {
            throw new IOException("region '" + name + "': BlockStates too short (" + states.length + " longs for " + volume + " blocks)");
        }
        List<Schematic.Block> blocks = new ArrayList<>();
        long i = 0;
        for (int y = 0; y < ay; y++) {
            for (int z = 0; z < az; z++) {
                for (int x = 0; x < ax; x++, i++) {
                    int idx = get(states, bits, i);
                    if (idx >= ids.size()) throw new IOException("region '" + name + "': palette index " + idx + " out of range");
                    String id = ids.get(idx);
                    if (isAir(id)) continue;
                    blocks.add(new Schematic.Block(x, y, z, id, props.get(idx)));
                }
            }
        }
        return new Schematic.Region(name, minX, minY, minZ, ax, ay, az, List.copyOf(blocks));
    }

    static int bitsFor(int paletteSize) {
        int bits = 32 - Integer.numberOfLeadingZeros(Math.max(1, paletteSize - 1));
        return Math.max(2, bits);
    }

    /** Litematica's LitematicaBitArray.getAt. */
    static int get(long[] a, int bits, long index) {
        long mask = (1L << bits) - 1;
        long start = index * bits;
        int startArr = (int) (start >> 6);
        int endArr = (int) (((index + 1) * bits - 1) >> 6);
        int startBit = (int) (start & 63);
        if (startArr == endArr) return (int) ((a[startArr] >>> startBit) & mask);
        int endOffset = 64 - startBit;
        return (int) (((a[startArr] >>> startBit) | (a[endArr] << endOffset)) & mask);
    }

    static boolean isAir(String id) {
        return id.equals("minecraft:air") || id.equals("minecraft:cave_air") || id.equals("minecraft:void_air");
    }
}
