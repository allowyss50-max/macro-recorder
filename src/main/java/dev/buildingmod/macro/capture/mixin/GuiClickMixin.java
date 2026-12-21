package dev.buildingmod.macro.capture.mixin;

import dev.buildingmod.macro.capture.EventRecorder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records slot clicks in any open container screen (chests, /shop menus, /home menus...).
 * 26.3: the old handleInventoryMouseClick(int,int,int,ClickType,Player) is now
 * handleContainerInput(int containerId, int slot, int button, ContainerInput input, Player player).
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class GuiClickMixin {
    @Inject(method = "handleContainerInput", at = @At("HEAD"))
    private void macrorecorder$onClick(int containerId, int slotId, int button, ContainerInput input, Player player,
                                       CallbackInfo ci) {
        try {
            EventRecorder rec = EventRecorder.get();
            if (rec == null) return;
            String item = "";
            AbstractContainerMenu menu = player.containerMenu;
            if (menu != null && slotId >= 0 && slotId < menu.slots.size()) {
                ItemStack stack = menu.getSlot(slotId).getItem();
                if (!stack.isEmpty()) item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            }
            Screen screen = Minecraft.getInstance().gui.screen();
            String title = screen == null ? "" : screen.getTitle().getString();
            rec.onGuiClick(slotId, button, inputName(input), title, item);
        } catch (RuntimeException | LinkageError e) {
            dev.buildingmod.macro.SafeTick.mixinFailed("menu click capture", e);
        }
    }

    private static String inputName(Object input) {
        return input instanceof Enum<?> e ? e.name() : String.valueOf(input);
    }
}
