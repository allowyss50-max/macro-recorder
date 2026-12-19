package dev.buildingmod.macro.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ItemSourcesTest {
    @TempDir
    Path tmp;

    @Test
    void bothSourcesKeptOnlyOneActive() throws Exception {
        Path f = tmp.resolve("item_sources.json");
        ItemSources.load(f);
        ItemSources.setChest("minecraft:cobblestone",
                new ItemSources.ChestSource("minecraft:overworld", 10, 64, -3, "Chest"));
        ItemSources.setShop("minecraft:cobblestone", new ItemSources.ShopSource(List.of(
                ItemSources.ShopStep.command("shop"),
                ItemSources.ShopStep.click("Shop", 11, 0, "PICKUP", "minecraft:cobblestone")), 64));
        assertEquals(ItemSources.Kind.SHOP, ItemSources.get("minecraft:cobblestone").activeKind());
        ItemSources.setActive("minecraft:cobblestone", ItemSources.Kind.CHEST);
        ItemSources.addSpent(12.5);
        ItemSources.save();

        ItemSources.load(f);
        ItemSources.Entry e = ItemSources.get("minecraft:cobblestone");
        assertEquals(ItemSources.Kind.CHEST, e.activeKind());
        assertEquals(10, e.chest.x());
        assertEquals(64, e.shop.quantity());
        assertEquals("shop", e.shop.steps().get(0).command());
        assertEquals(12.5, ItemSources.spent());
    }

    @Test
    void spendLimit() throws Exception {
        ItemSources.load(tmp.resolve("s.json"));
        assertFalse(ItemSources.canSpend(1, 0), "limit 0 = buying off");
        assertTrue(ItemSources.canSpend(100, 100));
        ItemSources.addSpent(60);
        assertFalse(ItemSources.canSpend(50, 100));
        ItemSources.resetSpent();
        assertTrue(ItemSources.canSpend(50, 100));
    }

    @Test
    void activeFallsBackToWhatExists() {
        ItemSources.Entry e = new ItemSources.Entry("x");
        assertNull(e.activeKind());
        e.active = ItemSources.Kind.SHOP;
        e.chest = new ItemSources.ChestSource("d", 0, 0, 0, "");
        assertEquals(ItemSources.Kind.CHEST, e.activeKind());
    }

    @Test
    void severalChestsPerItemAndV2FilesStillLoad() throws Exception {
        Path f = tmp.resolve("v2.json");
        java.nio.file.Files.writeString(f, "{\"spent\":3,\"items\":[{\"itemId\":\"minecraft:stone\",\"active\":\"CHEST\","
                + "\"chest\":{\"dimension\":\"d\",\"x\":1,\"y\":2,\"z\":3,\"containerTitle\":\"Chest\"}}]}");
        ItemSources.load(f);
        ItemSources.Entry e = ItemSources.get("minecraft:stone");
        assertEquals(1, e.chests.size(), "v2 single chest becomes the first of the list");

        ItemSources.addChest("minecraft:stone", new ItemSources.ChestSource("d", 5, 5, 5, "Barrel"));
        ItemSources.addChest("minecraft:stone", new ItemSources.ChestSource("d", 5, 5, 5, "Barrel"));
        ItemSources.addChest("minecraft:dirt", new ItemSources.ChestSource("d", 1, 2, 3, "Chest"));
        assertEquals(2, ItemSources.get("minecraft:stone").chests.size(), "same block not added twice");
        assertEquals(1, ItemSources.get("minecraft:stone").chest.x(), "primary stays the first one");
        assertEquals(2, ItemSources.allChests().size(), "shared chest counted once");
        ItemSources.save();

        ItemSources.load(f);
        ItemSources.removeChest("minecraft:stone", 0);
        e = ItemSources.get("minecraft:stone");
        assertEquals(1, e.chests.size());
        assertEquals(5, e.chest.x(), "primary moves to the next chest");
    }
}
