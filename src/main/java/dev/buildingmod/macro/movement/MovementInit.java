package dev.buildingmod.macro.movement;

import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.playback.TimelineHooks;

/** Movement replay: drift correction, creative flight, real input blocked while replaying. */
public final class MovementInit {
    private MovementInit() {}

    public static void init() {
        TimelineHooks.register(MovementReplay.INSTANCE);
        SafeTick.end("movement", mc -> MovementReplay.INSTANCE.endTick());
    }
}
