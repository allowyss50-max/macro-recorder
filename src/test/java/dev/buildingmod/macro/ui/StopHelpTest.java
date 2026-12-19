package dev.buildingmod.macro.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StopHelpTest {
    @Test
    void noTipWhenYouStoppedIt() {
        assertEquals("", StopHelp.tip("Stopped by you", "F7"));
        assertEquals("", StopHelp.tip("", "F7"));
        assertEquals("", StopHelp.tip(null, "F7"));
    }

    @Test
    void outOfItemsPointsToItemSources() {
        String t = StopHelp.tip("Out of minecraft:cobblestone", "F7");
        assertTrue(t.contains("Item sources"), t);
        assertTrue(t.contains("F7"), t);
    }

    @Test
    void everyOtherReasonGetsSomeTip() {
        for (String r : new String[]{"Stuck walking to 1 2 3", "Could not place stone at 1 2 3",
                "/home did not teleport within 10 s", "Expected \"Shop\" to open, it did not", "something odd"}) {
            assertTrue(!StopHelp.tip(r, "F7").isEmpty(), r);
        }
    }
}
