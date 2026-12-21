package dev.buildingmod.macro.playback.mixin;

import dev.buildingmod.macro.playback.CameraDriver;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smooth camera during playback: LocalPlayer's own getViewYRot/getViewXRot (vanilla returns the raw
 * angles here because the mouse turns them every frame). See {@link CameraDriver}.
 * require = 0: if a future version stops overriding these in LocalPlayer, {@link EntityViewMixin}
 * covers it (CameraTest fails if neither applies).
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerViewMixin {
    @Inject(method = "getViewYRot", at = @At("HEAD"), cancellable = true, require = 0)
    private void macrorecorder$viewYaw(float partialTick, CallbackInfoReturnable<Float> cir) {
        try {
            float v = CameraDriver.view((LocalPlayer) (Object) this, partialTick, true);
            if (!Float.isNaN(v)) cir.setReturnValue(v);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("playback camera view", e);
        }
    }

    @Inject(method = "getViewXRot", at = @At("HEAD"), cancellable = true, require = 0)
    private void macrorecorder$viewPitch(float partialTick, CallbackInfoReturnable<Float> cir) {
        try {
            float v = CameraDriver.view((LocalPlayer) (Object) this, partialTick, false);
            if (!Float.isNaN(v)) cir.setReturnValue(v);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("playback camera view", e);
        }
    }
}
