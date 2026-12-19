package dev.buildingmod.macro.movement;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.playback.TimelineHook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Abilities;

/**
 * Movement during replay (owner: "Replay walking and jumping exactly", HANDOFF T9).
 *
 * <ul>
 *   <li>While frames are being replayed the real keyboard, mouse buttons and mouse look can't change
 *       the replayed keys or camera (see the mixins in this package); the mod's own P combos and Esc
 *       still work, and a screen pauses playback as before.</li>
 *   <li>Drift correction: each tick the player's position is compared with where the recording was at
 *       the same tick; the difference is removed a little at a time by adding to the move input (an
 *       analog push, like a controller stick), never by teleporting. See {@link Drift}.</li>
 *   <li>Creative flight follows the recording: if the recorded flight state differs at the start of a
 *       tick (e.g. a double-tap jump landed a tick off), it is switched exactly like a double-tap does.
 *       Sprinting is kept in step the same way.</li>
 * </ul>
 *
 * Where the recording is replayed somewhere else (a wand placement, rotated or moved), targets are
 * relative to where the replay started, turned by the same quarter turn as the camera.
 */
public final class MovementReplay implements TimelineHook {
    public static final MovementReplay INSTANCE = new MovementReplay();

    /** Client ticks seen (END_CLIENT_TICK), to know that frames are still arriving. */
    private long clientTicks;
    /** Replay counts as active through this client tick (frames arrive every tick while playing). */
    private long activeThrough = -1;

    // Anchor: maps recorded positions to the world for the current run.
    private Recording anchoredFor;
    private int lastTick = Integer.MIN_VALUE;
    private boolean anchored;
    private boolean absolute;
    private double recX0, recY0, recZ0, worldX0, worldY0, worldZ0;
    private int turn;
    /** Previous frame's recorded position and the player's position then, to spot teleports. */
    private double[] lastRec;
    private double lastPlayerX, lastPlayerZ;
    /** A jump this big in one tick (recorded or real) is a teleport: start a new anchor. */
    private static final double TELEPORT = 8.0;

    /** Correction for the move input this tick, world blocks per tick (consumed by KeyboardInputMixin). */
    private double corrX, corrZ;
    private boolean haveCorrection;
    /** Latest horizontal error (blocks), for tests and the log. */
    private double lastError;

    private MovementReplay() {}

    // ---- TimelineHook ----------------------------------------------------------------------

    @Override
    public void beforeFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        Boolean fly = FrameState.flying(f);
        Abilities ab = p.getAbilities();
        if (fly != null && ab.mayfly && ab.flying != fly) {
            ab.flying = fly; // what a double-tap of jump does
            p.onUpdateAbilities();
        }
        Boolean sprint = FrameState.sprinting(f);
        if (sprint != null && p.isSprinting() != sprint) p.setSprinting(sprint);
    }

    @Override
    public void afterFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        activeThrough = clientTicks + 1;
        haveCorrection = false;
        double[] rec = FrameState.pos(f);
        if (rec == null) return;

        boolean jumped = lastRec != null && (dist(rec[0], rec[2], lastRec[0], lastRec[2]) > TELEPORT
                || dist(p.getX(), p.getZ(), lastPlayerX, lastPlayerZ) > TELEPORT);
        if (!anchored || recording != anchoredFor || (tick >= 0 && tick < lastTick) || jumped) anchor(p, recording, rec, f);
        lastTick = tick;
        lastRec = rec;
        lastPlayerX = p.getX();
        lastPlayerZ = p.getZ();

        double tx, tz;
        if (absolute) {
            tx = rec[0];
            tz = rec[2];
        } else {
            double[] d = Drift.rotate(rec[0] - recX0, rec[2] - recZ0, turn);
            tx = worldX0 + d[0];
            tz = worldZ0 + d[1];
        }
        double ex = tx - p.getX(), ez = tz - p.getZ();
        lastError = Math.sqrt(ex * ex + ez * ez);
        double[] c = Drift.correction(p.getX(), p.getZ(), tx, tz);
        if (c[0] == 0 && c[1] == 0) return;
        corrX = c[0];
        corrZ = c[1];
        haveCorrection = true;
    }

    @Override
    public void onStart(Minecraft mc, Recording recording) {
        anchored = false;
        lastRec = null;
        haveCorrection = false;
    }

    @Override
    public void onStop(Minecraft mc) {
        activeThrough = -1;
        anchored = false;
        lastRec = null;
        haveCorrection = false;
    }

    // ---- anchor ----------------------------------------------------------------------------

    /**
     * First frame of a run (or the recording looped / changed). If the camera is not turned and the
     * player is near the recorded spot, targets are the recorded coordinates themselves, so a start a
     * little off is corrected too. Otherwise targets follow the replay's own start point.
     */
    private void anchor(LocalPlayer p, Recording recording, double[] rec, Frame f) {
        anchoredFor = recording;
        turn = Drift.quarterTurn(p.getYRot(), f.yaw());
        double dx = p.getX() - rec[0], dz = p.getZ() - rec[2];
        absolute = turn == 0 && Math.sqrt(dx * dx + dz * dz) < Drift.GIVE_UP && Math.abs(p.getY() - rec[1]) < 1.5;
        recX0 = rec[0];
        recY0 = rec[1];
        recZ0 = rec[2];
        worldX0 = p.getX();
        worldY0 = p.getY();
        worldZ0 = p.getZ();
        anchored = true;
    }

    private static double dist(double ax, double az, double bx, double bz) {
        return Math.sqrt((ax - bx) * (ax - bx) + (az - bz) * (az - bz));
    }

    // ---- used by the mixins ------------------------------------------------------------------

    /** True while recorded frames are being applied (this tick or the last one). */
    public boolean active() {
        return clientTicks <= activeThrough;
    }

    void endTick() {
        clientTicks++;
        if (!active()) haveCorrection = false;
    }

    /**
     * Called right after vanilla turned the keys into a move vector (KeyboardInput.tick). Returns the
     * corrected (strafe, forward) or null to leave vanilla's vector alone.
     */
    public double[] correctInput(LocalPlayer p, double strafe, double forward) {
        if (!haveCorrection || !active()) return null;
        haveCorrection = false; // once per tick
        double full = p.getAbilities().flying ? Drift.FLY_SPEED : Drift.WALK_SPEED;
        double[] in = Drift.worldToInput(corrX / full, corrZ / full, p.getYRot());
        return Drift.add(strafe, forward, in[0], in[1]);
    }

    /**
     * Where the recording was at the start of frame f, in this run's world coordinates (x, y, z), mapped
     * the same way as the drift correction does; null before the first frame of a run is anchored or
     * when the frame has no position. The executor uses it to notice a push too big for the drift
     * correction (walk back, or stop and say why).
     */
    public double[] targetFor(Frame f) {
        double[] rec = FrameState.pos(f);
        if (rec == null || !anchored) return null;
        if (absolute) return new double[]{rec[0], rec[1], rec[2]};
        double[] d = Drift.rotate(rec[0] - recX0, rec[2] - recZ0, turn);
        return new double[]{worldX0 + d[0], worldY0 + (rec[1] - recY0), worldZ0 + d[1]};
    }

    /** Horizontal distance to the recorded position at the last replayed tick (blocks). */
    public double lastError() {
        return lastError;
    }
}
