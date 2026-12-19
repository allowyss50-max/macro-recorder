package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.playback.TimelineHooks;

/** T9 creative item sourcing: registers the timeline hook (executor resupply is in InventoryModule). */
public final class CreativeInit {
    private CreativeInit() {}

    public static void init() {
        TimelineHooks.register(new CreativeTimelineHook());
    }
}
