package dev.buildingmod.macro.editor;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** V7 entry: the editor key (U, rebindable) and the in-world highlight of selected actions. */
public final class EditorInit {
    private static KeyMapping openKey;

    private EditorInit() {}

    public static void init() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "editor"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.macrorecorder.editor.open", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), cat));
        LevelExtractionEvents.END_EXTRACTION.register(ctx -> dev.buildingmod.macro.SafeTick.run("editor", Minecraft.getInstance(),
                () -> EditorHighlight.onEndExtraction(ctx)));
        dev.buildingmod.macro.SafeTick.end("editor", EditorInit::onEndTick);
    }

    /** Opens the editor on top of `parent` (other screens may call this, e.g. a library button). */
    public static void open(Minecraft mc) {
        mc.gui.setScreen(new EditorScreen(mc.gui.screen()));
    }

    private static void onEndTick(Minecraft mc) {
        while (openKey.consumeClick()) {
            if (mc.gui.screen() == null) open(mc);
        }
    }
}
