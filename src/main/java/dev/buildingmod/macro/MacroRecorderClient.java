package dev.buildingmod.macro;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point (owned by the lead).
 * v1: START_CLIENT_TICK runs capture first, then raw playback.
 * v2: each workstream adds a class named exactly in MODULE_INITS with a public static void init()
 * that sets its field in {@link Services} and registers its own events. Missing classes are skipped,
 * so workstreams never edit this file. The executor tick runs at START_CLIENT_TICK after capture.
 */
public class MacroRecorderClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private static final String[] MODULE_INITS = {
            "dev.buildingmod.macro.config.ConfigInit",       // W4 settings + library (first: loads Settings)
            "dev.buildingmod.macro.extract.ExtractInit",     // W1 capture v2 + extractor
            "dev.buildingmod.macro.nav.NavInit",             // W5 Baritone navigation
            "dev.buildingmod.macro.homes.HomesInit",         // W6 homes + route planner
            "dev.buildingmod.macro.inventory.InventoryInit", // W7 inventory + resupply
            "dev.buildingmod.macro.inventory.CreativeInit",  // T9 creative: items from the creative inventory
            "dev.buildingmod.macro.safety.SafetyInit",       // W8 safety + survival
            "dev.buildingmod.macro.combat.CombatInit",       // W9 combat
            "dev.buildingmod.macro.exec.ExecInit",           // W2 executor + hotkeys + HUD
            "dev.buildingmod.macro.preview.PreviewInit",     // W3 preview + wand
            "dev.buildingmod.macro.schematic.SchematicInit", // V1 litematica import
            "dev.buildingmod.macro.materials.MaterialsInit", // V2 dry run + materials
            "dev.buildingmod.macro.reconnect.ReconnectInit", // V3 auto-reconnect + lobby rejoin
            "dev.buildingmod.macro.queue.QueueInit",         // V4 task queue
            "dev.buildingmod.macro.craft.CraftInit",         // V5 auto-craft
            "dev.buildingmod.macro.tools.ToolsInit",         // V6 tool upkeep
            "dev.buildingmod.macro.editor.EditorInit",       // V7 recording editor
            "dev.buildingmod.macro.coop.CoopInit",           // V8 co-op transport + V9 work split
            "dev.buildingmod.macro.ui.UiInit",               // UI: status badge + first-run welcome
            // v4 (contract: api/v4, docs/SPEC.md "v4")
            "dev.buildingmod.macro.drill.DrillInit",         // X1 special tools: drills 3x3x3/5x5x5, instamine
            "dev.buildingmod.macro.resume.ResumeInit",       // X2 continue after a crash
            "dev.buildingmod.macro.check.CheckInit",         // X3 end-of-build check + fix
            "dev.buildingmod.macro.part.PartInit",           // X4 build only some layers / a part
            "dev.buildingmod.macro.clear.ClearInit",         // X5 clear the area first
            "dev.buildingmod.macro.stats.StatsInit",         // X6 stats per build
            "dev.buildingmod.macro.coop.panel.TeamPanelInit",// X7 co-op team panel
            "dev.buildingmod.macro.movement.MovementInit",   // T9 movement replay: drift correction, flight, real input blocked
            // X8 shareable .mcmacro files: config/ + ui/ (no init)
            // X9 scheduled queue start: queue/ (QueueInit)
            // T9 smooth playback
            "dev.buildingmod.macro.playback.BlockAimHook",   // clicks land on the recorded block/face (timeline)
    };

    /** Modules whose init() threw (read by the smoke test and announced once in game). */
    public static final java.util.List<String> FAILED_MODULES = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean announcedFailures;

    @Override
    public void onInitializeClient() {
        // Each part guarded on its own: a bug in one never crashes the game or blocks the others.
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            SafeTick.run("capture", mc, () -> MacroServices.capture.onStartTick(mc));
            SafeTick.run("playback", mc, () -> MacroServices.playback.onStartTick(mc));
            SafeTick.run("executor", mc, () -> {
                if (Services.executor != null && Services.executor.isRunning()) Services.executor.tick(mc);
            });
        });
        try {
            dev.buildingmod.macro.playback.PlaybackModule.init();
        } catch (RuntimeException | LinkageError e) {
            FAILED_MODULES.add("playback");
            LOG.error("Module playback failed to init", e);
        }

        for (String cls : MODULE_INITS) {
            try {
                Class.forName(cls).getMethod("init").invoke(null);
                LOG.info("Loaded module {}", cls);
            } catch (ClassNotFoundException e) {
                LOG.debug("Module {} not present", cls);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                FAILED_MODULES.add(cls.substring(cls.lastIndexOf('.') + 1));
                LOG.error("Module {} failed to init", cls, e.getCause() != null ? e.getCause() : e);
            }
        }

        // A module that failed to load is otherwise silent: say so once when the player is in a world.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (announcedFailures || FAILED_MODULES.isEmpty() || mc.player == null) return;
            announcedFailures = true;
            mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "[Macro] Some parts did not load: " + String.join(", ", FAILED_MODULES)
                            + ". Check logs/latest.log."));
        });
    }
}
