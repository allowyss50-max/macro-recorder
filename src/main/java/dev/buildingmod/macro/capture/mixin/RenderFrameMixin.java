package dev.buildingmod.macro.capture.mixin;

import dev.buildingmod.macro.api.RenderFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Once per rendered frame, right after vanilla applied this frame's mouse movement to the camera.
 * Fires {@link RenderFrame} (shared by playback camera and recording).
 */
@Mixin(MouseHandler.class)
public abstract class RenderFrameMixin {
    @Inject(method = "handleAccumulatedMovement", at = @At("TAIL"))
    private void macrorecorder$afterMouseMove(CallbackInfo ci) {
        try {
            Minecraft mc = Minecraft.getInstance();
            RenderFrame.fire(mc, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("render frame capture", e);
        }
    }
}
