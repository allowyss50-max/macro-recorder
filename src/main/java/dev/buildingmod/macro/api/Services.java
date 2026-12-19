package dev.buildingmod.macro.api;

import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.*;

/**
 * Module registry for v2. Each workstream sets ITS field from its own init() (called by the lead's
 * entry point), never someone else's. null = module not merged yet; callers must handle null.
 */
public final class Services {
    private Services() {}

    public static ActionExtractor extractor;
    public static Executor executor;
    public static Navigator navigator;
    public static RoutePlanner routes;
    public static InventoryManager inventory;
    public static SafetyMonitor safety;
    public static CombatHandler combat;
    public static MacroLibrary library;
    /** Program currently selected in the UI / shown in the preview (W3 reads, W4 writes). */
    public static volatile MacroProgram selected;
}
