package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Registry for {@link TimelineHook}s; called by {@link FrameDriver}. Order = registration order. */
public final class TimelineHooks {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final List<TimelineHook> HOOKS = new CopyOnWriteArrayList<>();

    private TimelineHooks() {}

    public static void register(TimelineHook h) { if (h != null && !HOOKS.contains(h)) HOOKS.add(h); }

    static void before(Minecraft mc, LocalPlayer p, Recording r, int tick, Frame f) {
        for (TimelineHook h : HOOKS) try { h.beforeFrame(mc, p, r, tick, f); } catch (RuntimeException e) { failed(h, e); }
    }

    static void after(Minecraft mc, LocalPlayer p, Recording r, int tick, Frame f) {
        for (TimelineHook h : HOOKS) try { h.afterFrame(mc, p, r, tick, f); } catch (RuntimeException e) { failed(h, e); }
    }

    public static void start(Minecraft mc, Recording r) {
        for (TimelineHook h : HOOKS) try { h.onStart(mc, r); } catch (RuntimeException e) { failed(h, e); }
    }

    public static void stop(Minecraft mc) {
        for (TimelineHook h : HOOKS) try { h.onStop(mc); } catch (RuntimeException e) { failed(h, e); }
    }

    private static final java.util.Set<Class<?>> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Full stack trace once per hook, then one short line: a hook failing every frame must not flood the log. */
    private static void failed(TimelineHook h, RuntimeException e) {
        if (WARNED.add(h.getClass())) LOG.warn("timeline hook {} failed", h.getClass().getSimpleName(), e);
        else LOG.debug("timeline hook {} failed again: {}", h.getClass().getSimpleName(), e.toString());
    }
}
