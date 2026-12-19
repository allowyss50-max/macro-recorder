package dev.buildingmod.macro.capture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlacePropsTest {
    @Test
    void keepsOnlyHowTheBlockIsTurned() {
        assertEquals("[facing=south,half=bottom]", EventRecorder.placeProps(
                "Block{minecraft:oak_stairs}[facing=south,half=bottom,shape=straight,waterlogged=false]"));
        assertEquals("[axis=x]", EventRecorder.placeProps("Block{minecraft:oak_log}[axis=x]"));
        assertEquals("", EventRecorder.placeProps("Block{minecraft:stone}"));
        assertEquals("", EventRecorder.placeProps("Block{minecraft:oak_fence}[east=true,waterlogged=false]"));
        assertEquals("", EventRecorder.placeProps(null));
    }
}
