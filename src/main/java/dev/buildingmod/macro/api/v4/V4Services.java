package dev.buildingmod.macro.api.v4;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** v4 module registry (same rules as V3Services: set only your own field; callers are null-safe). */
public final class V4Services {
    private V4Services() {}

    /** Every module that wants executor events adds itself here. */
    public static final List<RunListener> listeners = new CopyOnWriteArrayList<>();
    /** Buttons on the Tools tab (in registration order, after the v3 ones). */
    public static final List<ToolButton> toolButtons = new CopyOnWriteArrayList<>();

    public static BreakToolPicker breakTools;
    public static AreaClearer clearer;
    public static BuildChecker checker;
}
