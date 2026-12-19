package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.action.CapturedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordedItemsTest {
    private static CapturedEvent ev(int tick, String type, String id) {
        return new CapturedEvent(tick, type, BlockPos.ZERO, Direction.UP, id, "", -1, -1);
    }

    private static String item(String block) {
        String base = block.contains("[") ? block.substring(0, block.indexOf('[')) : block;
        return base.equals("minecraft:wall_torch") ? "minecraft:torch" : base;
    }

    @Test
    void placesAndUsesByTick() {
        RecordedItems r = RecordedItems.of(List.of(
                ev(3, "PLACE", "minecraft:oak_stairs[facing=north]"),
                ev(5, "POSITION", ""),
                ev(7, "USE_ITEM", "minecraft:ender_pearl"),
                ev(9, "USE_BLOCK", ""), // empty hand: nothing to hold
                ev(11, "PLACE", "minecraft:wall_torch"),
                ev(11, "PLACE", "minecraft:stone"), // second hand, same tick: the first wins
                ev(12, "BREAK", "minecraft:dirt")), RecordedItemsTest::item);
        assertEquals("minecraft:oak_stairs", r.at(3));
        assertNull(r.at(5));
        assertEquals("minecraft:ender_pearl", r.at(7));
        assertNull(r.at(9));
        assertEquals("minecraft:torch", r.at(11));
        assertNull(r.at(12));
        assertEquals(7, r.nextAfter(3, 10).getKey());
        assertNull(r.nextAfter(7, 10));
        assertTrue(r.usedBetween("minecraft:torch", 8, 11));
        assertFalse(r.usedBetween("minecraft:torch", 0, 10));
        assertTrue(RecordedItems.of(null, RecordedItemsTest::item).isEmpty());
    }

    @Test
    void sourceIsTheBiggestStackNeverTheTarget() {
        String[] ids = new String[36];
        int[] counts = new int[36];
        java.util.Arrays.fill(ids, "");
        ids[2] = "minecraft:stone"; counts[2] = 10;
        ids[12] = "minecraft:stone"; counts[12] = 3;
        ids[20] = "minecraft:stone"; counts[20] = 40;
        assertEquals(20, RecordedItems.source(ids, counts, 0, "minecraft:stone"));
        counts[20] = 10; // tie with hotbar slot 2: main inventory first (other hotbar slots may be in use)
        assertEquals(20, RecordedItems.source(ids, counts, 0, "minecraft:stone"));
        assertEquals(-1, RecordedItems.source(ids, counts, 0, "minecraft:dirt"));
        ids[12] = ids[20] = "";
        assertEquals(-1, RecordedItems.source(ids, counts, 2, "minecraft:stone"));
    }
}
