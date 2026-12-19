package dev.buildingmod.macro.capture;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Mixin targets are only checked when the game starts, so CI checks them here by reflection:
 * a wrong signature fails the build instead of crashing Alex's game.
 */
class MinecraftSignaturesTest {
    @Test
    void guiClickMixinTargetExists() throws Exception {
        Class<?> gm = Class.forName("net.minecraft.client.multiplayer.MultiPlayerGameMode", false, getClass().getClassLoader());
        Class<?> input = Class.forName("net.minecraft.world.inventory.ContainerInput", false, getClass().getClassLoader());
        Class<?> player = Class.forName("net.minecraft.world.entity.player.Player", false, getClass().getClassLoader());
        boolean found = Arrays.stream(gm.getDeclaredMethods()).anyMatch(m -> m.getName().equals("handleContainerInput")
                && Arrays.equals(m.getParameterTypes(), new Class<?>[]{int.class, int.class, int.class, input, player}));
        String all = Arrays.stream(gm.getDeclaredMethods())
                .filter(m -> m.getName().toLowerCase().contains("click") || m.getName().toLowerCase().contains("inventory"))
                .map(Method::toString).collect(Collectors.joining("\n"));
        assertTrue(input.isEnum(), "ContainerInput is no longer an enum: GuiClick.clickType names need another source");
        assertTrue(found, "handleContainerInput(int,int,int,ContainerInput,Player) not found. Candidates:\n" + all);
    }
}
