package dev.buildingmod.macro.playback;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Camera during playback. ROOT CAUSE of the choppy ("a scatti") playback: LocalPlayer's camera reads
 * yRot/xRot directly every render frame (the mouse normally turns it at 60-240 fps), but playback set
 * them only once per tick (20 times a second), so the view jumped in steps.
 *
 * Fix: {@link #onTick} sets the exact recorded angles at tick time (movement direction, block
 * targeting and what the server sees stay tick-exact, no lag), and every render frame the player's
 * getViewYRot/getViewXRot (what vanilla's camera, hand and per-frame crosshair read; mixins in
 * playback/mixin) return the angles between this tick's and the next tick's recorded ones, at the
 * frame's partial tick. The real yRot/xRot are never touched between ticks, so nothing has to be
 * restored and a tick never sees an in-between angle. Vanilla calls getViewYRot(1.0) for the tick's
 * own block targeting: that returns the exact real angle.
 *
 * {@link #glideTo} is the same for the mod's own aims (executor, combat, co-op): the aim is exact at
 * once, the view eases there over a few ticks.
 *
 * Logic lives in {@link CameraState} (unit-tested); this class only connects it to the game.
 */
public final class CameraDriver {
    private static final CameraState STATE = new CameraState();
    private static final float[] OUT = new float[2];
    private static boolean registered;
    /** Cache: the camera asks yaw then pitch for the same partial tick. */
    private static float cachedPartial = Float.NaN;
    private static boolean cachedOk;
    private static final float[] CACHED = new float[2];

    private CameraDriver() {}

    /** Start of tick: exact angles now; nextYaw/nextPitch NaN = no glide (end, or wait tick next). */
    public static void onTick(LocalPlayer p, float yaw, float pitch, float nextYaw, float nextPitch) {
        onTick(p, yaw, pitch, nextYaw, nextPitch, null);
    }

    /**
     * Same, with sub-tick camera samples recorded between this tick and the next: triples
     * (t, yaw, pitch), t strictly increasing in (0,1), yaw offset already added. null = none.
     */
    public static void onTick(LocalPlayer p, float yaw, float pitch, float nextYaw, float nextPitch, float[] look) {
        ensureRegistered();
        p.setYRot(yaw);
        p.setXRot(pitch);
        STATE.play(yaw, pitch, nextYaw, nextPitch, look);
        cachedPartial = Float.NaN;
    }

    /**
     * Aim at (yaw, pitch) now (the real angles are set at once, so raycasts and placing are exact)
     * while the view turns there smoothly over {@code ticks} ticks (2-4 looks natural; 0 = snap).
     * Call it every tick with the same target as often as you like: it does not restart the turn.
     */
    public static void glideTo(LocalPlayer p, float yaw, float pitch, float ticks) {
        ensureRegistered();
        float fromYaw = p.getYRot(), fromPitch = p.getXRot();
        p.setYRot(yaw);
        p.setXRot(pitch);
        STATE.glide(fromYaw, fromPitch, yaw, pitch, ticks);
        cachedPartial = Float.NaN;
    }

    /**
     * The real angles were turned a little during a replay tick (a click corrected onto the recorded
     * block). The view keeps showing the recorded camera instead of snapping to the nudge.
     */
    public static void acceptNudge(LocalPlayer p) {
        STATE.acceptNudge(p.getYRot(), p.getXRot());
    }

    /** Stop overriding the view (stop, pause, wait tick). */
    public static void clear() {
        STATE.off();
        cachedPartial = Float.NaN;
    }

    public static boolean isActive() { return STATE.isActive(); }

    /**
     * Called by the view mixins for every getViewYRot/getViewXRot. Returns NaN when vanilla's own
     * value should be used.
     */
    public static float view(Entity entity, float partialTick, boolean yaw) {
        if (partialTick >= 1f) return Float.NaN; // tick-time targeting: exact real angles
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || entity != mc.player) return Float.NaN;
        if (partialTick != cachedPartial) {
            cachedOk = STATE.view(partialTick, OUT);
            CACHED[0] = OUT[0];
            CACHED[1] = OUT[1];
            cachedPartial = partialTick;
        }
        if (!cachedOk) return Float.NaN;
        return yaw ? CACHED[0] : CACHED[1];
    }

    private static void ensureRegistered() {
        if (registered) return;
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try {
                LocalPlayer p = mc.player;
                if (p == null) STATE.endTick(Float.NaN, Float.NaN);
                else STATE.endTick(p.getYRot(), p.getXRot());
            } catch (RuntimeException e) {
                STATE.off();
            }
            cachedPartial = Float.NaN;
        });
    }
}
