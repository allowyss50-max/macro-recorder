package dev.buildingmod.macro.api;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;

import java.util.ArrayList;
import java.util.List;

/** The keys that are recorded. Playback maps Recording.keyIds() through byId and skips nulls. */
public final class TrackedKeys {
    private TrackedKeys() {}

    public static List<KeyMapping> all(Options o) {
        List<KeyMapping> keys = new ArrayList<>(List.of(
                o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint,
                o.keyAttack, o.keyUse, o.keyPickItem, o.keyDrop, o.keySwapOffhand));
        keys.addAll(List.of(o.keyHotbarSlots));
        return keys;
    }

    public static KeyMapping byId(Options o, String id) {
        for (KeyMapping k : all(o)) if (k.getName().equals(id)) return k;
        return null;
    }
}
