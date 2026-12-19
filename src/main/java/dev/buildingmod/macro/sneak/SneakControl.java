package dev.buildingmod.macro.sneak;

import dev.buildingmod.macro.playback.KeyDriver;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Holds the sneak key for the executor's own steps (semantic mode: placing against a chest or door,
 * steps the player did while sneaking). Each executor tick: {@link #beginTick}, then the step calls
 * {@link #want} while it needs shift, then {@link #apply} at the end of the tick writes the key. So
 * consecutive steps that both want shift keep it held without a one-tick gap, and the key is let go
 * as soon as no step asks for it. The key is only ever released if this class pressed it, so the
 * player's own shift is never touched while nothing runs.
 */
public final class SneakControl {
    /** Ticks shift must be held before a click: the client sends the input packet on its next player tick. */
    static final int READY_TICKS = 2;
    /** Give up waiting for the client to crouch (e.g. flying) after this many ticks and click anyway. */
    static final int READY_TIMEOUT = 8;

    private boolean wanted;
    private boolean heldByUs;
    private int heldTicks;

    /** Start of an executor tick: nobody wants shift until a step says so. */
    public void beginTick() {
        wanted = false;
    }

    /** The current step needs shift held this tick. */
    public void want() {
        wanted = true;
    }

    /**
     * Recorded frames own the sneak key now (RAW segment / timeline mode, written by FrameDriver):
     * stop managing it without releasing it.
     */
    public void yieldToFrames() {
        wanted = false;
        heldByUs = false;
        heldTicks = 0;
    }

    /** End of an executor tick: hold or let go. */
    public void apply(Minecraft mc) {
        if (mc == null || mc.options == null) return;
        KeyMapping k = mc.options.keyShift;
        if (wanted) {
            KeyDriver.hold(k, true);
            heldByUs = true;
            heldTicks++;
        } else {
            if (heldByUs) KeyDriver.hold(k, false);
            heldByUs = false;
            heldTicks = 0;
        }
    }

    /** Stop/pause: let go now if we hold it. */
    public void release(Minecraft mc) {
        wanted = false;
        apply(mc);
    }

    /**
     * True once a click made now happens while sneaking, on the client and on the server: shift was
     * held for {@link #READY_TICKS} ticks and the player crouches (or the timeout passed).
     */
    public boolean ready(LocalPlayer player) {
        return heldTicks >= READY_TICKS && (player.isShiftKeyDown() || heldTicks >= READY_TIMEOUT);
    }

    public boolean isHeld() {
        return heldByUs;
    }
}
