package dev.buildingmod.macro.movement.mixin;

import dev.buildingmod.macro.movement.MovementReplay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the gentle drift correction to the move vector vanilla just built from the replayed keys. */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void macrorecorder$driftCorrection(CallbackInfo ci) {
        try {
            LocalPlayer p = Minecraft.getInstance().player;
            if (p == null || p.input != (Object) this) return;
            ClientInputAccessor acc = (ClientInputAccessor) this;
            Vec2 v = acc.macrorecorder$getMoveVector();
            double[] out = MovementReplay.INSTANCE.correctInput(p, v.x, v.y);
            if (out != null) acc.macrorecorder$setMoveVector(new Vec2((float) out[0], (float) out[1]));
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("movement drift correction", e);
        }
    }
}
