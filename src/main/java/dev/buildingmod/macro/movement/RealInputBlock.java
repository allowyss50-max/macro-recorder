package dev.buildingmod.macro.movement;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.TrackedKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * While a recording is being replayed, a key or mouse button bound to one of the replayed keys
 * (walk, jump, sneak, sprint, attack, use, hotbar...) does nothing, so a hand resting on the keyboard
 * can't fight the replay. Everything else still works: Esc, chat, the mod's P combos (they are
 * handled before Minecraft sees the key) and every key that is not replayed.
 */
public final class RealInputBlock {
    private RealInputBlock() {}

    public static boolean blocks(InputConstants.Key key) {
        if (key == null || !MovementReplay.INSTANCE.active()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.player == null) return false;
        String name = key.getName();
        for (KeyMapping k : TrackedKeys.all(mc.options)) {
            if (!k.isUnbound() && k.saveString().equals(name)) return true;
        }
        return false;
    }

    /** Mouse look is ignored while replaying: the camera follows the recording. */
    public static boolean blocksMouseLook() {
        return MovementReplay.INSTANCE.active();
    }
}
