package dev.buildingmod.macro.check;

import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;

/**
 * X3 entry: the end-of-build checker (the executor runs it after every build and runs the fix program
 * it makes, docs/SPEC.md "v4") and the "✔ Check my build" button on the Tools tab.
 */
public final class CheckInit {
    private CheckInit() {}

    public static void init() {
        V4Services.checker = new BuildCheckerImpl();
        V4Services.toolButtons.add(new ToolButton("check-build", "✔ Check my build",
                "Find blocks of the selected build that are wrong or missing, and fix them.", CheckScreen::new));
    }
}
