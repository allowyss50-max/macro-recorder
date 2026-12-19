package dev.buildingmod.macro.tools;

import dev.buildingmod.macro.api.v3.V3Services;

/** V6 entry: registers tool upkeep. The executor calls ensureTool before breaking and tick between actions. */
public final class ToolsInit {
    private ToolsInit() {}

    public static void init() {
        V3Services.tools = new ToolKeeperImpl();
    }
}
