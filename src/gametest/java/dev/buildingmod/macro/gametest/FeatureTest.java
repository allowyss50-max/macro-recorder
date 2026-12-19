package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.homes.HomesInit;
import dev.buildingmod.macro.preview.PreviewLayout;
import dev.buildingmod.macro.ui.Ui;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays through docs/TEST_GUIDE.md in a real client: real key presses (F6, F7, O…), real mouse
 * clicks in the world, the real screens and their buttons, and checks what happened in the world.
 * Each guide number is a soft check (see {@link Checks}); the report lists what passed.
 * Every part lives in its own file (PartA … PartH) so several people can work on them at once.
 */
@SuppressWarnings("UnstableApiUsage")
public class FeatureTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        TestWorld.c = context;
        // First world join of this game: the welcome screen should show (A2). Start from scratch.
        try {
            Files.deleteIfExists(ConfigPaths.root().resolve("welcome_seen"));
        } catch (Exception ignored) {
        }

        try (TestSingleplayerContext sp = context.worldBuilder().create()) {
            TestWorld.server = sp.getServer();
            // The welcome screen opens on this first join and pauses the world, so chunks only load
            // after part A closed it.
            context.waitTicks(20);
            new PartA().run();
            Kit.closeScreen(context);
            sp.getConnection().waitForChunksRender();
            TestWorld.setUpArea();
            for (TestWorld part : new TestWorld[]{new PartK(), new PartB(), new PartC(), new PartD(), new PartE(), new PartF(),
                    new PartG(), new PartH(), new PartCreative(), new PartS(), new PartT(), new PartP(), new PartV4(), new PartV4ShareQueue(), new PartRC(), new PartStatsTeam()}) {
                try {
                    part.run();
                } catch (Throwable t) {
                    Checks.LOG.error("{} stopped early", part.getClass().getSimpleName(), t);
                    Checks.check(part.getClass().getSimpleName(), "the part finished", () -> {
                        throw new AssertionError("stopped early: " + t);
                    });
                    Kit.closeScreen(context);
                }
            }
        }
        Checks.write();
        Checks.annotateSummary("Feature tests");
    }
}
