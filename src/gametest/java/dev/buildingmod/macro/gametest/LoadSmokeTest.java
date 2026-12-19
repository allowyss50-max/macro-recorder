package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.MacroRecorderClient;
import dev.buildingmod.macro.SafeTick;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.V3Services;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.List;

/**
 * Smoke test in a real client: the mod loads (mixins, keys, every module init), then in a fresh
 * singleplayer world it records a few seconds of walking, turns that into a program, runs it through
 * the executor, plays the raw recording back and stops everything. Any module tick error counts as
 * a failure even though the game itself survives it.
 */
@SuppressWarnings("UnstableApiUsage")
public class LoadSmokeTest implements FabricClientGameTest {
    private static final List<String> MODULES = List.of("capture", "playback", "executor", "config", "homes", "ui",
            "inventory", "safety", "preview", "schematic", "reconnect", "queue", "craft", "editor", "coop",
            "drill", "resume", "check", "part", "clear", "stats", "team");

    @Override
    public void runTest(ClientGameTestContext context) {
        // "Continue your build?" from an earlier test would open on join and pause the world.
        dev.buildingmod.macro.api.Settings.offerResume = false;
        check(MacroRecorderClient.FAILED_MODULES.isEmpty(), "modules failed to init: " + MacroRecorderClient.FAILED_MODULES);
        check(Services.executor != null, "executor not registered");
        check(Services.extractor != null, "extractor not registered");
        check(Services.navigator != null, "navigator not registered");
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("baritone")) {
            check(Services.navigator.getClass().getSimpleName().contains("Baritone"),
                    "Baritone is installed but the navigator is " + Services.navigator.getClass().getSimpleName());
        }
        check(Services.routes != null, "route planner not registered");
        check(Services.inventory != null, "inventory not registered");
        check(Services.safety != null, "safety not registered");
        check(Services.combat != null, "combat not registered");
        check(Services.library != null, "library not registered");
        check(V3Services.schematics != null, "schematic importer not registered");
        check(V3Services.materials != null, "material planner not registered");
        check(V3Services.queue != null, "task queue not registered");
        check(V3Services.crafter != null, "crafter not registered");
        check(V3Services.tools != null, "tool keeper not registered");
        check(V3Services.coop != null, "co-op not registered");

        // The first-run welcome screen would pause recording/playback in this test: mark it as seen.
        try {
            java.nio.file.Path seen = dev.buildingmod.macro.config.ConfigPaths.root().resolve("welcome_seen");
            java.nio.file.Files.createDirectories(seen.getParent());
            java.nio.file.Files.writeString(seen, "smoke test");
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write welcome_seen", e);
        }

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(20);
            context.setScreen(() -> null); // a join screen would pause the world
            singleplayer.getConnection().waitForChunksRender();
            context.waitTicks(20);

            // Record: walk forward and turn a little for 2 seconds.
            long framesBefore = dev.buildingmod.macro.api.RenderFrame.frameCount();
            // Turns the camera a little on every rendered frame, like a mouse would (full-detail capture).
            dev.buildingmod.macro.api.RenderFrame.Listener mouse = (mc, pt) -> {
                if (mc.player != null) mc.player.setYRot(mc.player.getYRot() + 0.25f);
            };
            dev.buildingmod.macro.api.RenderFrame.register(mouse);
            context.runOnClient(mc -> MacroServices.capture.start(mc));
            context.runOnClient(mc -> mc.options.keyUp.setDown(true));
            for (int i = 0; i < 40; i++) {
                context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 2f));
                context.waitTick();
            }
            context.runOnClient(mc -> mc.options.keyUp.setDown(false));
            context.waitTicks(5);
            Recording rec = context.computeOnClient(mc -> MacroServices.capture.stop());
            dev.buildingmod.macro.api.RenderFrame.unregister(mouse);
            check(rec != null && !rec.isEmpty(), "recording is empty");
            long rendered = dev.buildingmod.macro.api.RenderFrame.frameCount() - framesBefore;
            check(rendered > 0, "render-frame hook never fired (MouseHandler mixin)");
            int withLook = 0;
            for (dev.buildingmod.macro.api.Frame f : rec.frames()) {
                check(f.hasPos() && f.hasFlags(), "recorded frame without position/state");
                if (f.lookCount() > 0) withLook++;
            }
            check(rec.frames().get(0).is(dev.buildingmod.macro.api.Frame.ON_GROUND), "first frame not on ground");
            System.out.println("[smoke] full-detail capture: " + rec.ticks() + " ticks, " + rendered
                    + " rendered frames, " + withLook + " ticks with sub-tick camera samples");
            if (rendered > 3L * rec.ticks()) check(withLook > 0, "frames rendered but no sub-tick camera samples recorded");

            // Program through the extractor, run it with the executor.
            MacroProgram program = context.computeOnClient(mc -> Services.extractor.programFor(rec));
            check(program != null, "extractor returned no program");
            if (program.segments() != null && !program.segments().isEmpty()) {
                context.runOnClient(mc -> Services.executor.start(mc, program));
                context.waitTicks(100);
                context.runOnClient(mc -> Services.executor.stop(mc, "smoke test"));
            }

            // Raw playback (v1).
            context.runOnClient(mc -> MacroServices.playback.start(mc, rec, false));
            context.waitTicks(60);
            context.runOnClient(mc -> MacroServices.playback.stop(mc));
            context.waitTicks(5);

            // Open every screen once (each init + a few rendered frames), with a program selected.
            context.runOnClient(mc -> Services.selected = program);
            openAndClose(context, () -> new dev.buildingmod.macro.ui.SettingsScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.ImportScreen(new dev.buildingmod.macro.ui.LibraryScreen(null)));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.ItemSourcesScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.ChestListScreen(null, "minecraft:cobblestone"));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.DryRunScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.queue.QueueScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.queue.QueueLibraryScreen(new dev.buildingmod.macro.queue.QueueScreen(null)));
            openAndClose(context, dev.buildingmod.macro.schematic.SchematicScreen::new);
            openAndClose(context, () -> new dev.buildingmod.macro.editor.EditorScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.reconnect.ReconnectScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.HomesScreen(null));
            openAndClose(context, () -> new dev.buildingmod.macro.ui.WelcomeScreen(null));
            openAndClose(context, () -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, 2));
            // v4: every screen a module put on the Tools tab
            for (dev.buildingmod.macro.api.v4.ToolButton tb : dev.buildingmod.macro.api.v4.V4Services.toolButtons) {
                openAndClose(context, () -> tb.open().apply(null));
            }

            for (String m : MODULES) {
                check(SafeTick.failures(m) == 0, "the " + m + " module threw during ticks (see log)");
            }
        }
    }

    private static void openAndClose(ClientGameTestContext context,
                                     java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> screen) {
        context.setScreen(screen::get);
        context.waitTicks(5);
        context.setScreen(() -> null);
        context.waitTicks(2);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
