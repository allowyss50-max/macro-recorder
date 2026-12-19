package dev.buildingmod.macro.resume;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ResumeStateTest {
    private static ResumeState sample() {
        return new ResumeState("play.example.net", "castle", 1, 2, 37, 3, 0.62, false, false, false, 1000L,
                "Disconnected and could not reconnect");
    }

    @Test
    void roundTrip() {
        ResumeState s = sample();
        assertEquals(s, ResumeState.decode(s.encode()));
        ResumeState loop = new ResumeState("singleplayer:My World", "farm", 7, 0, 0, Integer.MAX_VALUE, 0.1,
                true, true, true, 5L, "");
        assertEquals(loop, ResumeState.decode(loop.encode()));
    }

    @Test
    void brokenOrNewerFilesAreIgnored() {
        assertNull(ResumeState.decode(""));
        assertNull(ResumeState.decode("{not json"));
        assertNull(ResumeState.decode("{\"format\":99,\"name\":\"x\"}"));
        assertNull(ResumeState.decode("{\"name\":\"no format\"}"));
    }

    @Test
    void progressIsClampedAndNamesDefaulted() {
        ResumeState s = new ResumeState(null, " ", 0, 0, 0, 1, 1.7, false, false, false, 0, null);
        assertEquals(1.0, s.progress());
        assertEquals("Unnamed", s.name());
        assertEquals("", s.world());
        assertFalse(s.sameWorld(""), "an unknown world never matches");
    }

    @Test
    void onlyStopsOnPurposeForgetTheSave() {
        assertTrue(ResumeState.stoppedOnPurpose("Stopped by you"));
        assertTrue(ResumeState.stoppedOnPurpose("Co-op run stopped by Steve"));
        assertFalse(ResumeState.stoppedOnPurpose("Left the world"));
        assertFalse(ResumeState.stoppedOnPurpose("Left the world: below 1 heart"));
        assertFalse(ResumeState.stoppedOnPurpose("Disconnected and could not reconnect"));
        assertFalse(ResumeState.stoppedOnPurpose("Could not place minecraft:stone at 1 2 3"));
        assertFalse(ResumeState.stoppedOnPurpose(null));
    }

    @Test
    void sameWorldIgnoresCaseAndSpaces() {
        assertTrue(sample().sameWorld(" Play.Example.NET "));
        assertFalse(sample().sameWorld("other.net"));
        assertFalse(sample().sameWorld(null));
    }

    @Test
    void textsForTheScreen() {
        assertEquals("62%", sample().percent());
        assertEquals("round 2 of 3", sample().roundText());
        assertEquals("", new ResumeState("w", "n", 0, 0, 0, 1, 0, false, false, false, 0, "").roundText());
        assertEquals("round 8 (loop)", new ResumeState("w", "n", 7, 0, 0, Integer.MAX_VALUE, 0, false, false, true, 0, "").roundText());
        assertEquals("just now", ResumeState.ago(0, 30_000));
        assertEquals("1 minute ago", ResumeState.ago(0, 60_000));
        assertEquals("5 minutes ago", ResumeState.ago(0, 5 * 60_000));
        assertEquals("2 hours ago", ResumeState.ago(0, 2 * 3_600_000L));
        assertEquals("3 days ago", ResumeState.ago(0, 3 * 86_400_000L));
        assertTrue(new ResumeState("w", "n", 0, 0, 0, 1, 0, false, false, false, 0, "").whyText().contains("crashed"));
        assertTrue(sample().whyText().contains("could not reconnect"));
    }

    @Test
    void movingKeepsEverythingElse() {
        ResumeState s = sample().at(2, 0, 5, 0.9, true, 77L);
        assertEquals(2, s.rep());
        assertEquals(0, s.segment());
        assertEquals(5, s.index());
        assertEquals(77L, s.savedAt());
        assertTrue(s.clearing());
        assertEquals("castle", s.name());
        assertEquals(3, s.reps());
        assertTrue(s.withFixing(true, 1).fixing());
        assertEquals("x", s.withReason("x", 1).reason());
    }

    @Test
    void storeSavesLoadsAndClears(@TempDir Path dir) throws Exception {
        ResumeStore store = new ResumeStore(dir);
        assertNull(store.load());
        MacroProgram p = new MacroProgram("castle", null, List.of(new Segment(0, new BlockPos(10, 64, 10),
                "minecraft:overworld", List.of(new MacroAction.PlaceBlock(1, new BlockPos(0, 0, 1), "minecraft:stone", Direction.UP)))),
                List.of(new Placement(new BlockPos(20, 64, 20), Rotation.CLOCKWISE_90)), 3);
        store.saveProgram(p);
        store.saveState(sample());
        ResumeStore.Saved saved = store.load();
        assertNotNull(saved);
        assertEquals(sample(), saved.state());
        assertEquals("castle", saved.program().name());
        assertEquals(new BlockPos(20, 64, 20), saved.program().placements().get(0).origin());
        assertEquals(Rotation.CLOCKWISE_90, saved.program().placements().get(0).rotation());
        store.clear();
        assertFalse(store.exists());
        assertNull(store.load());
    }

    @Test
    void halfSavedBuildIsForgotten(@TempDir Path dir) throws Exception {
        ResumeStore store = new ResumeStore(dir);
        store.saveState(sample()); // program file missing
        assertNull(store.load());
        assertFalse(Files.exists(dir.resolve("resume.json")));
    }
}
