package dev.buildingmod.macro.materials;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChestContentsTest {
    @TempDir
    Path tmp;

    @Test
    void onlySourceChestsArePersisted() throws Exception {
        ChestContents c = new ChestContents();
        String a = ChestContents.key("minecraft:overworld", 1, 2, 3);
        String b = ChestContents.key("minecraft:overworld", 9, 9, 9);
        c.put(a, Map.of("minecraft:stone", 640), 5L);
        c.put(b, Map.of("minecraft:dirt", 1), 6L);
        Path f = tmp.resolve("chest_contents.json");
        c.save(f, a::equals);

        ChestContents back = new ChestContents();
        back.load(f);
        assertEquals(640, back.get(a).items().get("minecraft:stone"));
        assertEquals(5L, back.get(a).seenAtMillis());
        assertNull(back.get(b));
    }
}
