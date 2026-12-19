package dev.buildingmod.macro.stats;

import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.config.ConfigPaths;

/** X6 stats per build: listener, tick and the "≡ Build stats" button on the Tools tab. */
public final class StatsInit {
    private StatsInit() {}

    private static StatsStore store;
    private static StatsRecorder recorder;

    public static void init() {
        store = new StatsStore(ConfigPaths.root().resolve("build_stats.json"));
        store.load();
        recorder = new StatsRecorder(store);
        V4Services.listeners.add(recorder);
        SafeTick.end("stats", recorder::tick);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> recorder.gameClosing());
        V4Services.toolButtons.add(new ToolButton("build-stats", "≡ Build stats",
                "See what each build did: blocks placed, how long it took and how much money it spent on /shop.",
                StatsScreen::new));
    }

    /** null if the module did not load. */
    public static StatsStore store() {
        return store;
    }

    /** null if the module did not load. */
    public static StatsRecorder recorder() {
        return recorder;
    }
}
