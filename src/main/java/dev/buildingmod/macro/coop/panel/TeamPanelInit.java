package dev.buildingmod.macro.coop.panel;

import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;

/** X7 co-op team panel: status broadcast every second and the "☻ Team" button on the Tools tab. */
public final class TeamPanelInit {
    private TeamPanelInit() {}

    private static TeamPanel panel;

    public static void init() {
        panel = new TeamPanel();
        V4Services.listeners.add(panel);
        SafeTick.end("team", panel::tick);
        V4Services.toolButtons.add(new ToolButton("team", "☻ Team",
                "See what each of your co-op game windows is doing right now: building, health, food and what they carry.",
                TeamScreen::new));
    }

    /** null if the module did not load. */
    public static TeamPanel panel() {
        return panel;
    }
}
