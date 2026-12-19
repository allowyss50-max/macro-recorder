package dev.buildingmod.macro.craft;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.v3.V3Services;

/** V5 entry: registers the crafter in {@link V3Services#crafter}. */
public final class CraftInit {
    private CraftInit() {}

    public static void init() {
        CrafterImpl crafter = new CrafterImpl();
        V3Services.crafter = crafter;
        // a craft in progress stops with the task
        dev.buildingmod.macro.SafeTick.end("craft", mc -> {
            if (crafter.busy() && (Services.executor == null || !Services.executor.isRunning())) crafter.cancel(mc);
        });
    }
}
