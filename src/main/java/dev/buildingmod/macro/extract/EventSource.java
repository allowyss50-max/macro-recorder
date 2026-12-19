package dev.buildingmod.macro.extract;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;

import java.io.IOException;
import java.util.List;

/** Where the world events of a finished recording come from (memory or the .events file). */
@FunctionalInterface
public interface EventSource {
    /** Events of {@code raw}, empty if none are known. */
    List<CapturedEvent> eventsFor(Recording raw) throws IOException;
}
