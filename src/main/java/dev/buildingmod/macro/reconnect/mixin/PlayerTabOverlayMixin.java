package dev.buildingmod.macro.reconnect.mixin;

import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remembers the tab-list header for lobby detection. require = 0: never crash if vanilla renames it. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Inject(method = "setHeader", at = @At("HEAD"), require = 0)
    private void macrorecorder$onSetHeader(Component header, CallbackInfo ci) {
        try {
            dev.buildingmod.macro.reconnect.ReconnectInit.onTabHeader(header);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("tab list header", e);
        }
    }
}
