package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.exec.BlockTargets;
import dev.buildingmod.macro.exec.Geometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Timeline replay: keeps every click on the block the recording clicked. On a tick where the recording
 * placed, used or was mining a block ({@link BlockTargets}), after the frame set the recorded camera, it
 * casts the ray vanilla is about to use. If it would miss (the player stands a few hundredths off, a
 * block in the way), the tick's aim is turned by the smallest amount that hits the recorded block and face,
 * and {@code mc.hitResult} is set to that hit so the click lands there this very tick.
 *
 * The camera stays smooth: the nudge only lives for the tick (CameraDriver draws every render frame from
 * the recorded angles), and it is never more than {@link #MAX_NUDGE} degrees. Held breaking stays on one
 * block, so mining is continuous instead of restarting on a neighbour.
 */
public final class BlockAimHook implements TimelineHook {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    /** Largest aim correction in degrees; a bigger miss means the player is somewhere else, leave it. */
    static final float MAX_NUDGE = 25f;
    private static final double INSET = 0.04;

    public static final BlockAimHook INSTANCE = new BlockAimHook();

    private Recording cachedFor;
    private Map<Integer, BlockTargets.Target> targets = Map.of();
    private int nudges;
    /**
     * A run that replays the recording where it was recorded (timeline mode or plain playback) is going:
     * only then are the recorded block positions the world positions. The executor also replays raw
     * frames for moved or rotated placements, without onStart: there this hook must not aim at the
     * recorded (old) spot.
     */
    private boolean inPlace;

    private BlockAimHook() {}

    public static void init() {
        TimelineHooks.register(INSTANCE);
    }

    @Override
    public void onStart(Minecraft mc, Recording recording) {
        load(recording);
        nudges = 0;
        inPlace = true;
    }

    @Override
    public void onStop(Minecraft mc) {
        if (nudges > 0) LOG.info("Block aim: corrected {} click(s) onto the recorded block", nudges);
        nudges = 0;
        inPlace = false;
    }

    @Override
    public void afterFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        if (!inPlace || recording == null || tick < 0 || mc.level == null) return;
        if (recording != cachedFor) load(recording);
        BlockTargets.Target t = targets.get(tick);
        if (t == null) return;
        // Timeline mode only runs a recording where it was recorded, so recorded positions are world positions.
        // When it can't be hit, the recorded aim stays (the end-of-build check fixes what is left).
        aimAt(mc, p, t.block(), t.face());
    }

    private void load(Recording recording) {
        cachedFor = recording;
        targets = Map.of();
        dev.buildingmod.macro.extract.EventSource src = dev.buildingmod.macro.extract.ExtractInit.events;
        if (recording == null || src == null) return;
        try {
            List<CapturedEvent> ev = src.eventsFor(recording);
            targets = BlockTargets.of(recording, ev);
        } catch (Exception e) {
            LOG.warn("Block aim: could not read the events of {}", recording.name(), e);
        }
    }

    /**
     * Makes this tick's click hit {@code block} on {@code face} (null = any face). True if it does now
     * (unchanged or nudged). Sets mc.hitResult to the hit.
     */
    boolean aimAt(Minecraft mc, LocalPlayer p, BlockPos block, Direction face) {
        double range = p.blockInteractionRange();
        Vec3 eye = p.getEyePosition();
        float yaw = p.getYRot(), pitch = p.getXRot();
        BlockHitResult now = clip(mc, p, eye, yaw, pitch, range);
        if (hits(now, block, face)) {
            mc.hitResult = now;
            return true;
        }
        BlockState state = mc.level.getBlockState(block);
        if (state.isAir()) return false;
        AABB box = bounds(mc, state, block);
        Vec3 dir = view(yaw, pitch);
        List<Direction> faces = new ArrayList<>();
        if (face != null) {
            faces.add(face);
        } else {
            for (Direction d : Direction.values()) if (facing(eye, box, d)) faces.add(d);
        }
        BlockHitResult best = null;
        float bestYaw = 0, bestPitch = 0, bestCost = Float.MAX_VALUE;
        for (Direction d : faces) {
            for (Vec3 point : new Vec3[]{pointOnFace(eye, dir, box, d), faceCentre(box, d)}) {
                if (point == null || eye.distanceTo(point) > range) continue;
                Vec3 to = point.subtract(eye);
                float ny = yaw + Geometry.wrapDegrees(Geometry.yawTo(to.x, to.z) - yaw);
                float np = Geometry.pitchTo(to.x, to.y, to.z);
                float cost = Math.abs(ny - yaw) + Math.abs(np - pitch);
                if (cost > MAX_NUDGE || cost >= bestCost) continue;
                BlockHitResult hit = clip(mc, p, eye, ny, np, range);
                if (!hits(hit, block, face)) continue;
                best = hit;
                bestYaw = ny;
                bestPitch = np;
                bestCost = cost;
            }
        }
        if (best == null) return false;
        p.setYRot(bestYaw);
        p.setXRot(bestPitch);
        CameraDriver.acceptNudge(p); // the view stays on the recorded camera, no one-tick snap
        mc.hitResult = best;
        nudges++;
        return true;
    }

    static boolean hits(HitResult r, BlockPos block, Direction face) {
        return r instanceof BlockHitResult b && r.getType() == HitResult.Type.BLOCK
                && b.getBlockPos().equals(block) && (face == null || b.getDirection() == face);
    }

    private static BlockHitResult clip(Minecraft mc, LocalPlayer p, Vec3 eye, float yaw, float pitch, double range) {
        Vec3 end = eye.add(view(yaw, pitch).scale(range));
        return mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
    }

    /** Vanilla's view vector (Entity.calculateViewVector). */
    static Vec3 view(float yaw, float pitch) {
        double f = Math.toRadians(pitch), g = Math.toRadians(-yaw);
        double h = Math.cos(g), i = Math.sin(g), j = Math.cos(f), k = Math.sin(f);
        return new Vec3(i * j, -k, h * j);
    }

    private static AABB bounds(Minecraft mc, BlockState state, BlockPos block) {
        VoxelShape shape = state.getShape(mc.level, block);
        AABB local = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        return local.move(block.getX(), block.getY(), block.getZ());
    }

    /** The eye is on the outer side of that face, so the face can be seen. */
    static boolean facing(Vec3 eye, AABB box, Direction d) {
        return switch (d) {
            case UP -> eye.y > box.maxY;
            case DOWN -> eye.y < box.minY;
            case EAST -> eye.x > box.maxX;
            case WEST -> eye.x < box.minX;
            case SOUTH -> eye.z > box.maxZ;
            case NORTH -> eye.z < box.minZ;
        };
    }

    static Vec3 faceCentre(AABB box, Direction d) {
        double cx = (box.minX + box.maxX) / 2, cy = (box.minY + box.maxY) / 2, cz = (box.minZ + box.maxZ) / 2;
        return switch (d) {
            case UP -> new Vec3(cx, box.maxY, cz);
            case DOWN -> new Vec3(cx, box.minY, cz);
            case EAST -> new Vec3(box.maxX, cy, cz);
            case WEST -> new Vec3(box.minX, cy, cz);
            case SOUTH -> new Vec3(cx, cy, box.maxZ);
            case NORTH -> new Vec3(cx, cy, box.minZ);
        };
    }

    /**
     * Where the recorded ray crosses the face's plane, pulled just inside the face: the smallest change of
     * aim, and it keeps the upper/lower half the recording clicked (slabs, stairs). null if the ray runs
     * away from the plane.
     */
    static Vec3 pointOnFace(Vec3 eye, Vec3 dir, AABB box, Direction d) {
        Direction.Axis axis = d.getAxis();
        double plane = switch (d) {
            case UP -> box.maxY;
            case DOWN -> box.minY;
            case EAST -> box.maxX;
            case WEST -> box.minX;
            case SOUTH -> box.maxZ;
            case NORTH -> box.minZ;
        };
        double e = eye.get(axis), v = dir.get(axis);
        if (Math.abs(v) < 1e-6) return null;
        double s = (plane - e) / v;
        if (s <= 0) return null;
        Vec3 hit = eye.add(dir.scale(s));
        double x = axis == Direction.Axis.X ? plane : clamp(hit.x, box.minX, box.maxX);
        double y = axis == Direction.Axis.Y ? plane : clamp(hit.y, box.minY, box.maxY);
        double z = axis == Direction.Axis.Z ? plane : clamp(hit.z, box.minZ, box.maxZ);
        return new Vec3(x, y, z);
    }

    private static double clamp(double v, double min, double max) {
        double in = Math.min(INSET, (max - min) / 4);
        return Math.max(min + in, Math.min(max - in, v));
    }
}
