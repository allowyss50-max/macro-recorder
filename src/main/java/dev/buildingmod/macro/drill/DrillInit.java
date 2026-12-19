package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;

/**
 * X1 entry: special tools (server drills 3x3x3 / 5x5x5 around the mined block, instamine tools).
 * Loads config/macrorecorder/special_tools.json, registers the BreakToolPicker and the "⛏ Special tools"
 * button on the Tools tab.
 */
public final class DrillInit {
    private DrillInit() {}

    public static void init() {
        SpecialTools.load();
        V4Services.breakTools = new DrillPicker();
        V4Services.toolButtons.add(new ToolButton("special-tools", "⛏ Special tools",
                "Set up your server's drills (3×3×3, 5×5×5) and instamine tools so the mod can use them safely.",
                SpecialToolsScreen::new));
    }
}
