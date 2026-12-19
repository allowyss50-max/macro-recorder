package dev.buildingmod.macro.preview;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.event.client.player.ClientHotbarScrollEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * W3 entry: preview rendering, placement wand and their keys (category "Macro Recorder: Preview",
 * all rebindable in Controls). Called by the lead's module loader; touches nothing outside preview/.
 */
public final class PreviewInit {
    private static KeyMapping toggleKey;
    private static KeyMapping forwardKey;
    private static KeyMapping backKey;
    private static KeyMapping leftKey;
    private static KeyMapping rightKey;
    private static KeyMapping upKey;
    private static KeyMapping downKey;
    private static KeyMapping resetKey;

    private PreviewInit() {}

    public static void init() {
        KeyMapping.Category cat = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("macrorecorder", "preview"));
        toggleKey = key("key.macrorecorder.preview.toggle", InputConstants.UNKNOWN.getValue(), cat);
        forwardKey = key("key.macrorecorder.wand.forward", InputConstants.KEY_UP, cat);
        backKey = key("key.macrorecorder.wand.back", InputConstants.KEY_DOWN, cat);
        leftKey = key("key.macrorecorder.wand.left", InputConstants.KEY_LEFT, cat);
        rightKey = key("key.macrorecorder.wand.right", InputConstants.KEY_RIGHT, cat);
        upKey = key("key.macrorecorder.wand.up", InputConstants.KEY_PAGEUP, cat);
        downKey = key("key.macrorecorder.wand.down", InputConstants.KEY_PAGEDOWN, cat);
        resetKey = key("key.macrorecorder.wand.reset", InputConstants.KEY_HOME, cat);

        LevelExtractionEvents.END_EXTRACTION.register(ctx -> dev.buildingmod.macro.SafeTick.run("preview", Minecraft.getInstance(),
                () -> PreviewRenderer.onEndExtraction(ctx)));
        UseBlockCallback.EVENT.register(PlacementWand::onUseBlock);
        UseItemCallback.EVENT.register(PlacementWand::onUseItem);
        ClientPreAttackCallback.EVENT.register(PlacementWand::onPreAttack);
        ClientHotbarScrollEvents.ALLOW.register((inv, a, b, horizontal, vertical) -> PlacementWand.allowScroll(vertical));
        dev.buildingmod.macro.SafeTick.end("preview", PreviewInit::onEndTick);
    }

    private static KeyMapping key(String name, int keyCode, KeyMapping.Category cat) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, InputConstants.Type.KEYBOARD, keyCode, cat));
    }

    private static void onEndTick(Minecraft mc) {
        PlacementWand.tickSave();
        if (mc.player == null) return;
        while (toggleKey.consumeClick()) {
            PreviewState.visible = !PreviewState.visible;
            dev.buildingmod.macro.ui.Notice.show(PreviewState.visible ? "◎ Preview shown (hold a stick to move it)" : "Preview hidden (press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.preview.toggle") + " to show it)");
        }
        while (forwardKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.FORWARD);
        while (backKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.BACK);
        while (leftKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.LEFT);
        while (rightKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.RIGHT);
        while (upKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.UP);
        while (downKey.consumeClick()) PlacementWand.nudge(mc, WandEdits.Nudge.DOWN);
        while (resetKey.consumeClick()) PlacementWand.reset(mc);
        PlacementWand.tickHud(mc);
    }
}
