package dev.buildingmod.macro.api.v4;

import net.minecraft.client.gui.screens.Screen;

import java.util.function.Function;

/**
 * A big button on the Tools tab of the settings screen. Modules add theirs in init():
 * {@code V4Services.toolButtons.add(new ToolButton("⛏ Special tools", "tip", MyScreen::new))}.
 * open gets the settings screen as parent. The smoke test and screenshot tour open every one.
 * id = short stable name for screenshots ("special-tools").
 */
public record ToolButton(String id, String label, String tip, Function<Screen, Screen> open) {}
