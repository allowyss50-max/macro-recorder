package dev.buildingmod.macro.mixin;

import dev.buildingmod.macro.keys.ComboKeys;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** P and P+key combos (see ComboKeys): runs before Minecraft sees the key, and can swallow it. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void macrorecorder$combo(long window, int action, KeyEvent event, CallbackInfo ci) {
        try {
            if (ComboKeys.onKey(event.key(), action)) ci.cancel();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("macrorecorder").warn("Key combo failed", e);
        }
    }
}
