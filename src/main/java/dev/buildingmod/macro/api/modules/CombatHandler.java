package dev.buildingmod.macro.api.modules;

import net.minecraft.client.Minecraft;

/** W9 combat. isHandling() true while fighting a mob that attacked the player; executor waits. */
public interface CombatHandler {
    void tick(Minecraft mc);
    boolean isHandling();
}
