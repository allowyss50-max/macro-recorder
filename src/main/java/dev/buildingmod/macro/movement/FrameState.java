package dev.buildingmod.macro.movement;

import dev.buildingmod.macro.api.Frame;

/** The per-tick state the capture thread stores in {@link Frame} (position and flags), read in one place. */
final class FrameState {
    private FrameState() {}

    /** Feet position at the start of the tick, or null for recordings made before it was stored. */
    static double[] pos(Frame f) {
        double[] p = f.pos();
        return p != null && p.length >= 3 ? p : null;
    }

    /** True/false when known, null when the recording has no flags. */
    static Boolean flying(Frame f) {
        int fl = f.flags();
        return fl < 0 ? null : (fl & Frame.FLYING) != 0;
    }

    static Boolean sprinting(Frame f) {
        int fl = f.flags();
        return fl < 0 ? null : (fl & Frame.SPRINTING) != 0;
    }
}
