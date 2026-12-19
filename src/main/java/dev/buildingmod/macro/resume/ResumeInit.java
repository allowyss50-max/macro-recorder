package dev.buildingmod.macro.resume;

import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.config.ConfigPaths;

/** X2 continue after a crash: the tracker (executor events + offer on join) and the Tools button. */
public final class ResumeInit {
    private ResumeInit() {}

    public static void init() {
        ResumeTracker.INSTANCE.attach(new ResumeStore(ConfigPaths.root()));
        V4Services.listeners.add(ResumeTracker.INSTANCE);
        SafeTick.end("resume", ResumeTracker.INSTANCE::onEndTick);
        V4Services.toolButtons.add(new ToolButton("continue-build", "↻ Continue build",
                "Continue a build that stopped because Minecraft closed, crashed or you got disconnected.",
                parent -> new ResumeScreen(parent, null)));
    }
}
