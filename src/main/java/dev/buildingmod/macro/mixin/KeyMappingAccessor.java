package dev.buildingmod.macro.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
    @Accessor("clickCount")
    int macrorecorder$getClickCount();

    @Accessor("clickCount")
    void macrorecorder$setClickCount(int value);
}
