package dev.buildingmod.macro.api.modules;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;

import java.util.List;

/** W1 capture. extract() is a pure function, unit-testable. */
public interface ActionExtractor {
    List<Segment> extract(Recording raw, List<CapturedEvent> events);

    /**
     * Program for a finished recording, using the events captured during it (also persisted next to
     * the recording so this works after a restart). Default placements (recordedOrigin, Rotation.NONE),
     * repetitions = Settings.repetitions. W2 calls this right after capture.stop().
     */
    MacroProgram programFor(Recording raw);
}
