package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.mixin.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;

/**
 * Sets a key's held state and pending presses during playback.
 * Owner: "sneak/shift" thread (toggle keys) and "movement input" thread (the real keyboard must not
 * overwrite replayed keys while playing).
 *
 * <p>Toggle keys: with "Sneak: Toggle" or "Sprint: Toggle" on, {@code ToggleKeyMapping.setDown(true)}
 * FLIPS the state and {@code setDown(false)} does nothing. Replaying a held shift with plain
 * {@code setDown(true)} every tick therefore went on/off/on/off (sneak only "partly worked"), and
 * releasing it left the player sneaking. {@link #hold} writes the wanted held state whatever the
 * option is: it only touches the key when the state differs, and corrects a toggle flip. It uses only
 * the public KeyMapping API, so it keeps working if the toggle class changes.
 */
public final class KeyDriver {
    private KeyDriver() {}

    public static void set(KeyMapping k, boolean down, int clicks) {
        hold(k, down);
        ((KeyMappingAccessor) k).macrorecorder$setClickCount(clicks);
    }

    public static void release(KeyMapping k) {
        set(k, false, 0);
    }

    /**
     * Makes {@code k.isDown() == down}, for normal and toggle keys alike. Leaves pending presses alone.
     * Normal key: setDown(down). Toggle key in toggle mode: setDown(true) flips, setDown(false) is
     * ignored, so a wrong result after the first call is fixed with one flip.
     */
    public static void hold(KeyMapping k, boolean down) {
        if (k == null || k.isDown() == down) return;
        k.setDown(down);
        if (k.isDown() != down) k.setDown(true);
    }
}
