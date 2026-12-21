package dev.buildingmod.macro.movement.mixin;

import dev.buildingmod.macro.movement.RealInputBlock;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mouse turns the player through Entity.turn; ignored for our own player while replaying. */
@Mixin(Entity.class)
public abstract class EntityTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void macrorecorder$replayLook(double yRot, double xRot, CallbackInfo ci) {
        try {
            if ((Object) this instanceof LocalPlayer && RealInputBlock.blocksMouseLook()) ci.cancel();
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("mouse look block", e);
        }
    }
}
