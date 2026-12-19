package dev.buildingmod.macro.homes;

import dev.buildingmod.macro.api.action.MacroAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HomeStoreTest {
    private static Home guiHome() {
        return new Home("base", "minecraft:overworld", 10, 70, -20, List.of(
                TeleportStep.command("homes", 0),
                TeleportStep.guiClick("Your homes", 13, 0, "PICKUP", "minecraft:red_bed", 0.5, 0.4,
                        new double[]{0.1, 0.2, 0.5, 0.4}, 12)),
                60, 1234L);
    }

    @Test
    void savesAndLoadsAcrossInstances(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("homes.json");
        HomeStore a = new HomeStore(f);
        a.put(guiHome());
        HomeStore b = new HomeStore(f);
        b.load();
        Home h = b.get("BASE").orElseThrow();
        assertEquals(10, h.x());
        assertEquals(-20, h.z());
        assertEquals(2, h.steps().size());
        TeleportStep click = h.steps().get(1);
        assertEquals(13, click.slot());
        assertEquals("Your homes", click.title());
        assertEquals("minecraft:red_bed", click.expectedItemId());
        assertArrayEquals(new double[]{0.1, 0.2, 0.5, 0.4}, click.mousePath(), 1e-9);
        assertEquals(12, click.delayTicks());
        assertEquals("homes", h.steps().get(0).command());
    }

    @Test
    void sameNameReplacesAndRemoveWorks(@TempDir Path dir) throws IOException {
        HomeStore s = new HomeStore(dir.resolve("homes.json"));
        s.put(guiHome());
        s.put(new Home("Base", "minecraft:overworld", 1, 2, 3, List.of(TeleportStep.command("home base", 0)), 40, 0));
        assertEquals(1, s.all().size());
        assertEquals(1, s.all().get(0).x());
        assertEquals("home_1", s.nextDefaultName());
        assertTrue(s.remove("base"));
        assertTrue(s.all().isEmpty());
    }

    @Test
    void missingFileMeansNoHomes(@TempDir Path dir) throws IOException {
        HomeStore s = new HomeStore(dir.resolve("nope.json"));
        s.load();
        assertTrue(s.all().isEmpty());
    }

    @Test
    void brokenFileIsReported() {
        assertThrows(IOException.class, () -> HomeStore.decode("{not json"));
    }

    @Test
    void teleportActionsMarkTheTeleportingStepAndWait() {
        List<MacroAction> cmdOnly = HomeActions.teleportTo(
                new Home("b", "minecraft:overworld", 0, 0, 0, List.of(TeleportStep.command("home b", 0)), 50, 0),
                0, 0, 0);
        assertEquals(2, cmdOnly.size());
        assertTrue(((MacroAction.Command) cmdOnly.get(0)).teleports());
        assertEquals(50, ((MacroAction.RawInput) cmdOnly.get(1)).frames().size());

        List<MacroAction> gui = HomeActions.teleportTo(guiHome(), 0, 0, 0);
        assertFalse(((MacroAction.Command) gui.get(0)).teleports());
        assertEquals(12, ((MacroAction.RawInput) gui.get(1)).frames().size());
        MacroAction.GuiClick click = (MacroAction.GuiClick) gui.get(2);
        assertEquals(13, click.slot());
        assertEquals("Your homes", click.title());
        assertEquals(60, ((MacroAction.RawInput) gui.get(3)).frames().size());
    }
}
