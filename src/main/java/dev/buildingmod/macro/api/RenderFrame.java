package dev.buildingmod.macro.api;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Called once per rendered frame, right after vanilla turned the camera by the mouse movement
 * (MouseHandler.handleAccumulatedMovement TAIL, see capture/mixin/RenderFrameMixin). The ONE shared
 * render-frame hook: playback drives the camera here (CameraDriver), recording samples it (TickCapture).
 * A listener that throws is logged once and never breaks rendering.
 */
public final class RenderFrame {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    @FunctionalInterface
    public interface Listener {
        /** partialTick in [0,1): how far the game is between the last tick and the next. */
        void onFrame(Minecraft mc, float partialTick);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile long frames;
    private static boolean warned;

    private RenderFrame() {}

    public static void register(Listener l) {
        if (l != null && !LISTENERS.contains(l)) LISTENERS.add(l);
    }

    public static void unregister(Listener l) {
        LISTENERS.remove(l);
    }

    /** Frames seen since start (tests check the hook really fires). */
    public static long frameCount() { return frames; }

    public static void fire(Minecraft mc, float partialTick) {
        frames++;
        for (Listener l : LISTENERS) {
            try {
                l.onFrame(mc, partialTick);
            } catch (Throwable t) {
                if (!warned) {
                    warned = true;
                    LOG.warn("Render-frame listener failed (further errors hidden)", t);
                }
            }
        }
    }
}
