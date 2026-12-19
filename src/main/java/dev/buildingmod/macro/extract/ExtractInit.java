package dev.buildingmod.macro.extract;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.capture.EventLog;
import dev.buildingmod.macro.capture.EventRecorder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** W1 module init (called by the entry point): world-event capture + action extractor. */
public final class ExtractInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/extract");

    /** World events (PLACE, BREAK...) of a recording, for timeline hooks; null before init. */
    public static volatile EventSource events;

    private ExtractInit() {}

    public static void init() {
        EventLog log = new EventLog(
                FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("recordings"));
        EventRecorder.register(new EventRecorder(log));
        events = log::eventsFor;
        Services.extractor = new DefaultActionExtractor(events, LOG::warn);
    }
}
