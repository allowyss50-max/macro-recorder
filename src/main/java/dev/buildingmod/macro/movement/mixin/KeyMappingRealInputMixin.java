package dev.buildingmod.macro.movement.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.movement.RealInputBlock;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Real key/mouse-button presses go through these two; ignored for replayed keys while replaying. */
@Mixin(KeyMapping.class)
public abstract class KeyMappingRealInputMixin {
    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void macrorecorder$replaySet(InputConstants.Key key, boolean down, CallbackInfo ci) {
        try {
            if (RealInputBlock.blocks(key)) ci.cancel();
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("KeyMapping.set hook", e);
        }
    }

    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void macrorecorder$replayClick(InputConstants.Key key, CallbackInfo ci) {
        try {
            if (RealInputBlock.blocks(key)) ci.cancel();
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("KeyMapping.click hook", e);
        }
    }
}
