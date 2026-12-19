package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * The ONE place a recorded {@link Frame} is turned into game input. Both raw playback
 * ({@link PlaybackEngine}) and the executor's RAW segments call this, so every smoothness fix lands in
 * both paths. See HANDOFF.md T9 "Smooth playback" for who owns which part.
 *
 * Contract: called at START_CLIENT_TICK, before vanilla reads input. {@code next} is the frame that
 * will be applied on the following tick (null at the end, or when it is a wait tick); the camera
 * driver uses it to glide between the two on every render frame.
 */
public final class FrameDriver {
    private FrameDriver() {}

    /** keys[i] belongs to f.down()[i] / f.clicks()[i]; null entries are skipped. */
    public static void apply(Minecraft mc, LocalPlayer player, Recording recording, int tick,
                             KeyMapping[] keys, Frame f, Frame next, float yawOffset) {
        TimelineHooks.before(mc, player, recording, tick, f);
        float[] look = f.look();
        if (next == null) {
            look = null; // no next angle to glide to: samples past the end would be dropped anyway
        } else if (look != null && yawOffset != 0f) {
            look = look.clone();
            for (int i = 1; i < look.length; i += 3) look[i] += yawOffset;
        }
        CameraDriver.onTick(player, f.yaw() + yawOffset, f.pitch(),
                next == null ? Float.NaN : next.yaw() + yawOffset,
                next == null ? Float.NaN : next.pitch(), look);
        int slot = f.hotbarSlot();
        if (slot >= 0 && slot <= 8 && player.getInventory().getSelectedSlot() != slot) {
            player.getInventory().setSelectedSlot(slot);
        }
        int n = Math.min(keys.length, Math.min(f.down().length, f.clicks().length));
        for (int i = 0; i < n; i++) {
            if (keys[i] != null) KeyDriver.set(keys[i], f.down()[i], f.clicks()[i]);
        }
        TimelineHooks.after(mc, player, recording, tick, f);
    }

    /**
     * The hotbar slot that is selected when this frame's clicks are handled. Frame.hotbarSlot() is
     * the slot at the START of the tick; a number key pressed in the same tick (recorded as a click on
     * key.hotbar.N) switches before vanilla handles use/attack (it checks the slots 1..9 in order, so
     * the last pressed wins). Hooks that put the recorded item "in hand" must use this slot.
     */
    public static int slotUsed(Recording r, Frame f) {
        int slot = f.hotbarSlot();
        if (r == null || r.keyIds() == null) return slot;
        int pressed = -1;
        java.util.List<String> ids = r.keyIds();
        int n = Math.min(ids.size(), f.clicks().length);
        for (int i = 0; i < n; i++) {
            if (f.clicks()[i] <= 0) continue;
            String id = ids.get(i);
            if (!id.startsWith("key.hotbar.")) continue;
            try {
                int k = Integer.parseInt(id.substring("key.hotbar.".length())) - 1;
                if (k >= 0 && k <= 8) pressed = Math.max(pressed, k);
            } catch (NumberFormatException ignored) {
                // not a slot key
            }
        }
        return pressed >= 0 ? pressed : slot;
    }

    /** Wait tick or pause: all keys up, camera stops gliding. */
    public static void release(KeyMapping[] keys) {
        CameraDriver.clear();
        for (KeyMapping k : keys) if (k != null) KeyDriver.release(k);
    }
}
