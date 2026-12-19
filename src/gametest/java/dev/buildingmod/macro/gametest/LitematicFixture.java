package dev.buildingmod.macro.gametest;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a small .litematic the way Litematica does (version 6, gzipped NBT through Minecraft's own NbtIo,
 * blocks packed in a LitematicaBitArray), so the in-game test loads a real file instead of a unit fixture.
 *
 * "CI hut" (19 blocks), two regions:
 * <ul>
 *   <li>"floor": 3x1x3 stone at y=0.</li>
 *   <li>"walls": stored with a NEGATIVE size (Position 2,1,2 / Size -3,2,-3 = x,z 0..2, y 1..2), like a
 *       selection dragged towards minus: an oak_planks ring at y=1 (8), an oak_stairs facing north in the
 *       middle at y=1, and a torch on the south-east corner plank at y=2.</li>
 * </ul>
 */
final class LitematicFixture {
    record Block(int x, int y, int z, String id, Map<String, String> props) {}

    /** Every block of the hut in schematic coordinates (relative to the schematic origin). */
    static final List<Block> BLOCKS = new ArrayList<>();

    static {
        for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) BLOCKS.add(new Block(x, 0, z, "minecraft:stone", Map.of()));
        for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) {
            if (x == 1 && z == 1) BLOCKS.add(new Block(x, 1, z, "minecraft:oak_stairs",
                    Map.of("facing", "north", "half", "bottom", "shape", "straight", "waterlogged", "false")));
            else BLOCKS.add(new Block(x, 1, z, "minecraft:oak_planks", Map.of()));
        }
        BLOCKS.add(new Block(2, 2, 2, "minecraft:torch", Map.of()));
    }

    static final String NAME = "CI hut";

    private LitematicFixture() {}

    static void write(Path file) throws IOException {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 6);
        root.putInt("SubVersion", 1);
        root.putInt("MinecraftDataVersion", 4556);
        CompoundTag meta = new CompoundTag();
        meta.putString("Name", NAME);
        meta.putString("Author", "ci");
        meta.putString("Description", "");
        meta.putInt("RegionCount", 2);
        meta.putInt("TotalVolume", 27);
        meta.putInt("TotalBlocks", BLOCKS.size());
        meta.putLong("TimeCreated", 1_700_000_000_000L);
        meta.putLong("TimeModified", 1_700_000_000_000L);
        meta.put("EnclosingSize", vec(3, 3, 3));
        root.put("Metadata", meta);

        CompoundTag regions = new CompoundTag();
        regions.put("floor", region(0, 0, 0, 3, 1, 3, 0, 0, 0));
        // negative size: Position is the max corner, the region spans x/z 0..2 and y 1..2
        regions.put("walls", region(2, 1, 2, -3, 2, -3, 0, 1, 0));
        root.put("Regions", regions);
        Files.createDirectories(file.getParent());
        NbtIo.writeCompressed(root, file);
    }

    /** One region; (minX, minY, minZ) = its lowest corner, used to pick this region's blocks. */
    private static CompoundTag region(int px, int py, int pz, int sx, int sy, int sz, int minX, int minY, int minZ) {
        int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
        Map<String, Integer> paletteIndex = new LinkedHashMap<>();
        List<Block> paletteBlocks = new ArrayList<>();
        paletteIndex.put("minecraft:air", 0);
        paletteBlocks.add(new Block(0, 0, 0, "minecraft:air", Map.of()));
        int[] cells = new int[ax * ay * az];
        for (Block b : BLOCKS) {
            int x = b.x() - minX, y = b.y() - minY, z = b.z() - minZ;
            if (x < 0 || y < 0 || z < 0 || x >= ax || y >= ay || z >= az) continue;
            String key = b.id() + b.props();
            Integer idx = paletteIndex.get(key);
            if (idx == null) {
                idx = paletteBlocks.size();
                paletteIndex.put(key, idx);
                paletteBlocks.add(b);
            }
            cells[(y * az + z) * ax + x] = idx;
        }
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, paletteBlocks.size() - 1)));
        long[] packed = new long[(int) ((cells.length * (long) bits + 63) / 64)];
        for (int i = 0; i < cells.length; i++) set(packed, bits, i, cells[i]);

        CompoundTag r = new CompoundTag();
        r.put("Position", vec(px, py, pz));
        r.put("Size", vec(sx, sy, sz));
        ListTag palette = new ListTag();
        for (Block b : paletteBlocks) {
            CompoundTag e = new CompoundTag();
            e.putString("Name", b.id());
            if (!b.props().isEmpty()) {
                CompoundTag p = new CompoundTag();
                b.props().forEach(p::putString);
                e.put("Properties", p);
            }
            palette.add(e);
        }
        r.put("BlockStatePalette", palette);
        r.putLongArray("BlockStates", packed);
        r.put("TileEntities", new ListTag());
        r.put("Entities", new ListTag());
        r.put("PendingBlockTicks", new ListTag());
        r.put("PendingFluidTicks", new ListTag());
        return r;
    }

    /** Litematica's LitematicaBitArray.setAt: entries packed back to back, may span two longs. */
    private static void set(long[] a, int bits, long index, int value) {
        long mask = (1L << bits) - 1;
        long start = index * bits;
        int startArr = (int) (start >> 6);
        int endArr = (int) (((index + 1) * bits - 1) >> 6);
        int startBit = (int) (start & 63);
        a[startArr] = a[startArr] & ~(mask << startBit) | ((long) value & mask) << startBit;
        if (startArr != endArr) {
            int endOffset = 64 - startBit;
            int j1 = bits - endOffset;
            a[endArr] = a[endArr] >>> j1 << j1 | ((long) value & mask) >> endOffset;
        }
    }

    private static CompoundTag vec(int x, int y, int z) {
        CompoundTag t = new CompoundTag();
        t.putInt("x", x);
        t.putInt("y", y);
        t.putInt("z", z);
        return t;
    }
}
