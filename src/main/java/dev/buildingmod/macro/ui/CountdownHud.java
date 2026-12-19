package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.config.SetupRecorder;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Draws the 3-2-1 countdown right above the selected hotbar slot, then a small "recording" tag. */
public final class CountdownHud {
    private CountdownHud() {}

    public static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath("macrorecorder", "setup_countdown"), CountdownHud::extract);
    }

    private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!SetupRecorder.isActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int slot = mc.player.getInventory().getSelectedSlot();
        // Vanilla hotbar: 182 px wide, centred, 22 px high at the bottom; each slot is 20 px.
        int slotCenterX = g.guiWidth() / 2 - 91 + 11 + slot * 20;
        int aboveHotbarY = g.guiHeight() - 22 - 4;
        if (SetupRecorder.phase() == SetupRecorder.Phase.COUNTDOWN) {
            String n = Integer.toString(SetupRecorder.countdownSeconds());
            g.pose().pushMatrix();
            g.pose().translate(slotCenterX, aboveHotbarY - 16);
            g.pose().scale(2f, 2f);
            g.centeredText(mc.font, n, 0, 0, 0xFFFFD040);
            g.pose().popMatrix();
        } else {
            String what = SetupRecorder.kind() == ItemSources.Kind.CHEST ? "chest" : "/shop";
            g.centeredText(mc.font, "● REC " + what, slotCenterX, aboveHotbarY - 9, 0xFFFF5050);
        }
    }
}
