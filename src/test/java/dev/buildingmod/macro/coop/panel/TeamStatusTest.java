package dev.buildingmod.macro.coop.panel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TeamStatusTest {
    private static TeamStatus sample() {
        return new TeamStatus("Alt1", TeamStatus.State.BUILDING, "Building \"house\"", 0.42, 120,
                18.5f, 20f, 17, 10, 64, -30, "minecraft:overworld", "minecraft:oak_planks", 12,
                Map.of("minecraft:oak_planks", 128), 12345L);
    }

    @Test
    void jsonRoundTripThroughTheWire() {
        TeamStatus s = sample();
        JsonObject wire = JsonParser.parseString(s.toJson().toString()).getAsJsonObject();
        TeamStatus back = TeamStatus.fromJson("Alt1", wire);
        assertEquals(s, back);
    }

    @Test
    void senderNameWinsAndBadFieldsGetDefaults() {
        JsonObject o = new JsonObject();
        o.addProperty("player", "Liar");
        o.addProperty("state", "DANCING");
        o.addProperty("progress", "lots");
        JsonObject items = new JsonObject();
        items.addProperty("minecraft:stone", "x");
        items.addProperty("minecraft:dirt", 5);
        o.add("items", items);
        TeamStatus t = TeamStatus.fromJson("Alt2", o);
        assertEquals("Alt2", t.player());
        assertEquals(TeamStatus.State.IDLE, t.state());
        assertEquals(-1, t.progress());
        assertEquals(Map.of("minecraft:dirt", 5), t.items());
        assertNotNull(TeamStatus.fromJson("Alt3", null));
    }

    @Test
    void summarizeAddsStacksAndKeepsBiggest() {
        List<Map.Entry<String, Integer>> stacks = new ArrayList<>();
        stacks.add(new SimpleEntry<>("minecraft:stone", 64));
        stacks.add(new SimpleEntry<>("minecraft:dirt", 10));
        stacks.add(new SimpleEntry<>("minecraft:stone", 64));
        stacks.add(new SimpleEntry<>("", 3));
        stacks.add(new SimpleEntry<>("minecraft:torch", 10));
        stacks.add(new SimpleEntry<>("minecraft:apple", 1));
        Map<String, Integer> m = TeamStatus.summarize(stacks, 3);
        assertEquals(List.of("minecraft:stone", "minecraft:dirt", "minecraft:torch"), List.copyOf(m.keySet()));
        assertEquals(128, m.get("minecraft:stone"));
    }

    @Test
    void distanceAndStale() {
        TeamStatus s = sample();
        assertEquals(0, s.distanceTo(10, 64, -30, "minecraft:overworld"));
        assertEquals(5, s.distanceTo(13, 64, -26, "minecraft:overworld"));
        assertEquals(-1, s.distanceTo(10, 64, -30, "minecraft:the_nether"));
        assertFalse(TeamStatus.isStale(1000, 5000, 5000));
        assertTrue(TeamStatus.isStale(1000, 7000, 5000));
    }

    @Test
    void tooManyItemsOnTheWireAreCut() {
        JsonObject o = new JsonObject();
        JsonObject items = new JsonObject();
        for (int i = 0; i < 30; i++) items.addProperty("minecraft:item" + i, i + 1);
        o.add("items", items);
        assertEquals(TeamStatus.MAX_ITEMS, TeamStatus.fromJson("A", o).items().size());
    }
}
