package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.InputCapture;
import dev.buildingmod.macro.api.LookSamples;
import dev.buildingmod.macro.api.RenderFrame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.TrackedKeys;
import dev.buildingmod.macro.mixin.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Records one {@link Frame} per client tick while recording. Called at START_CLIENT_TICK, before
 * vanilla handles key bindings, so {@code clickCount} still holds this tick's unconsumed presses.
 * Ticks without a player (loading screens) are skipped.
 *
 * Full detail: each frame also stores the player position and state at the tick start, and the camera
 * as it was on every rendered frame until the next tick ({@link Frame#look()}), sampled through the
 * shared {@link RenderFrame} hook right after vanilla applied the mouse movement. So a 144 fps mouse
 * turn is kept at 144 fps instead of 20 steps a second. World events (placements, commands...) are
 * recorded alongside by {@link EventRecorder} when the extract module is loaded.
 */
public final class TickCapture implements InputCapture {
    private static final DateTimeFormatter NAME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private boolean recording;
    private List<KeyMapping> keys = List.of();
    private List<String> keyIds = List.of();
    private final List<Frame> frames = new ArrayList<>();
    private String name = "";
    private long createdAt;
    private double startX, startY, startZ;
    private boolean haveStart;

    // Sub-tick camera samples of the last added frame (raw; turned into Frame.look at the next tick).
    private static final int RAW_CAP = 512;
    private final long[] sampleTimes = new long[RAW_CAP];
    private final float[] sampleYaw = new float[RAW_CAP];
    private final float[] samplePitch = new float[RAW_CAP];
    private int sampleCount;
    private long tickStartNanos;
    /** Ticks are normally 50 ms apart; used to close the last frame when recording stops. */
    private static final long TICK_NANOS = 50_000_000L;

    public TickCapture() {
        RenderFrame.register((mc, partialTick) -> onRenderFrame(mc));
    }

    @Override
    public void start(Minecraft mc) {
        frames.clear();
        sampleCount = 0;
        keys = List.copyOf(TrackedKeys.all(mc.options));
        List<String> ids = new ArrayList<>(keys.size());
        for (KeyMapping k : keys) ids.add(k.getName());
        keyIds = List.copyOf(ids);
        createdAt = System.currentTimeMillis();
        name = "macro_" + LocalDateTime.now().format(NAME_FORMAT);
        startX = startY = startZ = 0;
        haveStart = false;
        if (mc.player != null) takeStart(mc.player);
        recording = true;
        EventRecorder ev = EventRecorder.get();
        if (ev != null) ev.begin(name, createdAt);
    }

    @Override
    public void onStartTick(Minecraft mc) {
        if (!recording) return;
        LocalPlayer p = mc.player;
        long now = System.nanoTime();
        if (p == null) {
            sampleCount = 0; // a gap (loading screen): the camera samples before it belong to no tick
            return;
        }
        closeLastFrame(now);
        if (!haveStart) takeStart(p); // start() ran without a player: use the first real tick
        int n = keys.size();
        boolean[] down = new boolean[n];
        int[] clicks = new int[n];
        for (int i = 0; i < n; i++) {
            KeyMapping k = keys.get(i);
            down[i] = k.isDown();
            clicks[i] = ((KeyMappingAccessor) k).macrorecorder$getClickCount();
        }
        frames.add(new Frame(p.getYRot(), p.getXRot(), p.getInventory().getSelectedSlot(), down, clicks,
                null, new double[]{p.getX(), p.getY(), p.getZ()}, flags(p)));
        tickStartNanos = now;
        sampleCount = 0;
        EventRecorder ev = EventRecorder.get();
        if (ev != null) ev.onTick(mc, frames.size() - 1);
    }

    /** Player state bits for {@link Frame#flags()}. */
    static int flags(LocalPlayer p) {
        int f = 0;
        if (p.getAbilities().flying) f |= Frame.FLYING;
        if (p.isSprinting()) f |= Frame.SPRINTING;
        if (p.isShiftKeyDown()) f |= Frame.SNEAKING;
        if (p.onGround()) f |= Frame.ON_GROUND;
        if (p.getAbilities().instabuild) f |= Frame.CREATIVE;
        return f;
    }

    /** Every rendered frame (after the mouse turned the camera): remember where the camera is. */
    void onRenderFrame(Minecraft mc) {
        if (!recording || frames.isEmpty()) return;
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (sampleCount == RAW_CAP) { // > 10000 fps or a stalled tick: keep the newest half
            int half = RAW_CAP / 2;
            System.arraycopy(sampleTimes, half, sampleTimes, 0, half);
            System.arraycopy(sampleYaw, half, sampleYaw, 0, half);
            System.arraycopy(samplePitch, half, samplePitch, 0, half);
            sampleCount = half;
        }
        sampleTimes[sampleCount] = System.nanoTime();
        sampleYaw[sampleCount] = p.getYRot();
        samplePitch[sampleCount] = p.getXRot();
        sampleCount++;
    }

    /** Attaches the camera samples taken since the last frame was added; {@code tickEnd} = next tick start. */
    private void closeLastFrame(long tickEnd) {
        if (frames.isEmpty() || sampleCount == 0) {
            sampleCount = 0;
            return;
        }
        int last = frames.size() - 1;
        Frame f = frames.get(last);
        float[] look = LookSamples.build(sampleTimes, sampleYaw, samplePitch, sampleCount, tickStartNanos,
                Math.max(tickEnd, tickStartNanos + 1), f.yaw(), f.pitch());
        if (look != null) frames.set(last, f.withLook(look));
        sampleCount = 0;
    }

    private void takeStart(LocalPlayer p) {
        startX = p.getX();
        startY = p.getY();
        startZ = p.getZ();
        haveStart = true;
    }

    @Override
    public Recording stop() {
        EventRecorder ev = EventRecorder.get();
        if (ev != null && recording) ev.end(Minecraft.getInstance());
        if (recording) closeLastFrame(Math.max(System.nanoTime(), tickStartNanos + TICK_NANOS));
        Recording r = new Recording(name.isEmpty() ? "empty" : name, createdAt, keyIds,
                List.copyOf(frames), startX, startY, startZ);
        recording = false;
        frames.clear();
        sampleCount = 0;
        return r;
    }

    @Override
    public void cancel() {
        EventRecorder ev = EventRecorder.get();
        if (ev != null && recording) ev.cancel();
        recording = false;
        frames.clear();
    }

    @Override
    public boolean isRecording() { return recording; }

    @Override
    public int ticks() { return frames.size(); }
}
