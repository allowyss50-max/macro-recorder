package dev.buildingmod.macro.combat;

import dev.buildingmod.macro.api.Services;

/** W9 entry: registers the combat handler. The executor calls its tick (safety -> combat -> step). */
public final class CombatInit {
    private CombatInit() {}

    public static void init() {
        Services.combat = new CombatController();
    }
}
