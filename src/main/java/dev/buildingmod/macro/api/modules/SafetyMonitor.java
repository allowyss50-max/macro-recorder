package dev.buildingmod.macro.api.modules;

import net.minecraft.client.Minecraft;

/**
 * W8 safety. tick() runs BEFORE the executor every tick while a task runs.
 * RUNNING = all fine; FAILED = stop the task with reason. Takes over control (returns BUSY via
 * isHandling) while auto-eating, digging out, sealing liquids; the executor waits meanwhile.
 */
public interface SafetyMonitor {
    TaskStatus tick(Minecraft mc, ExpectedState expected);
    boolean isHandling();

    /** What the executor expects right now, so drift / external pushes can be detected. */
    record ExpectedState(double x, double y, double z, double tolerance) {}
}
