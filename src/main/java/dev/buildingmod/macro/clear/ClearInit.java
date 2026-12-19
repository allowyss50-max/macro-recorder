package dev.buildingmod.macro.clear;

import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.api.v4.V4Services;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * X5 entry: "Clear the area first" (Settings.clearAreaFirst, Build tab). Registers the AreaClearer and
 * tells the player in chat what the clearing will do.
 */
public final class ClearInit {
    private ClearInit() {}

    public static void init() {
        AreaClearerImpl clearer = new AreaClearerImpl();
        V4Services.clearer = clearer;
        V4Services.listeners.add(new RunListener() {
            @Override
            public void clearing(Minecraft mc, int plannedBreaks, int pass) {
                if (mc.player == null) return;
                String line = ClearPlan.summary(pass, clearer.lastBlocks, plannedBreaks, clearer.lastDrillBreaks, clearer.lastSize);
                dev.buildingmod.macro.ui.Notice.remember(line); // the in-game tests read the history
                mc.player.sendSystemMessage(Component.literal(line));
            }
        });
    }
}
