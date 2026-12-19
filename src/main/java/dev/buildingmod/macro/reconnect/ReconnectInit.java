package dev.buildingmod.macro.reconnect;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * V3 entry: auto-reconnect + proxy-lobby rejoin. Settings screen: hotkey (unbound by default, see
 * Controls > Macro Recorder: Reconnect) or the "Reconnect rules" button on the multiplayer screen.
 */
public final class ReconnectInit {
    private ReconnectInit() {}

    private static KeyMapping screenKey;

    public static void init() {
        ReconnectConfig.load();
        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "reconnect"));
        screenKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.macrorecorder.reconnect_rules",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(() -> ReconnectController.onJoin(mc)));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) ReconnectController.onGameMessage(message);
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            ReconnectController.onScreenInit(mc, screen);
            if (screen instanceof JoinMultiplayerScreen) {
                Screens.getWidgets(screen).add(Button.builder(Component.literal("Reconnect rules"),
                        b -> mc.gui.setScreen(new ReconnectScreen(screen))).bounds(5, 5, 100, 20).build());
            }
        });
        dev.buildingmod.macro.SafeTick.end("reconnect", ReconnectInit::onEndTick);
    }

    private static void onEndTick(Minecraft mc) {
        while (screenKey.consumeClick()) {
            if (mc.gui.screen() == null) mc.gui.setScreen(new ReconnectScreen(null));
        }
        ReconnectController.tick(mc);
    }

    /** Called by the tab-list mixin. */
    public static void onTabHeader(Component header) {
        ReconnectController.onTabHeader(header);
    }
}
