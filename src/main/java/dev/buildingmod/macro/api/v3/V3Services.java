package dev.buildingmod.macro.api.v3;

/** v3 module registry (same rules as api.Services: set only your own field; callers null-safe). */
public final class V3Services {
    private V3Services() {}

    public static SchematicImporter schematics;
    public static MaterialPlanner materials;
    public static TaskQueue queue;
    public static Crafter crafter;
    public static ToolKeeper tools;
    public static Coop coop;
}
