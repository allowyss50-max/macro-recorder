package dev.buildingmod.macro.playback.mixin;

import dev.buildingmod.macro.playback.CameraDriver;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smooth camera during playback, base-class side: used when the local player is riding (LocalPlayer
 * then calls super) or if LocalPlayer no longer overrides these. Only the local player is affected.
 */
@Mixin(Entity.class)
public abstract class EntityViewMixin {
    @Inject(method = "getViewYRot", at = @At("HEAD"), cancellable = true, require = 0)
    private void macrorecorder$viewYaw(float partialTick, CallbackInfoReturnable<Float> cir) {
        try {
            float v = CameraDriver.view((Entity) (Object) this, partialTick, true);
            if (!Float.isNaN(v)) cir.setReturnValue(v);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("playback camera view", e);
        }
    }

    @Inject(method = "getViewXRot", at = @At("HEAD"), cancellable = true, require = 0)
    private void macrorecorder$viewPitch(float partialTick, CallbackInfoReturnable<Float> cir) {
        try {
            float v = CameraDriver.view((Entity) (Object) this, partialTick, false);
            if (!Float.isNaN(v)) cir.setReturnValue(v);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("playback camera view", e);
        }
    }
}
