package dev.buildingmod.macro.movement.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientInput.class)
public interface ClientInputAccessor {
    @Accessor("moveVector")
    Vec2 macrorecorder$getMoveVector();

    @Accessor("moveVector")
    void macrorecorder$setMoveVector(Vec2 v);
}
