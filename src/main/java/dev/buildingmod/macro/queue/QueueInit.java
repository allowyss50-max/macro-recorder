package dev.buildingmod.macro.queue;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.v3.V3Services;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * V4 entry: loads config/macrorecorder/queue.json, sets {@link V3Services#queue}, and registers the
 * key that opens the queue screen (J). Other screens can open it with {@link #openScreen}.
 */
public final class QueueInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private static FileTaskQueue queue;
    private static KeyMapping openKey;

    private QueueInit() {}

    public static FileTaskQueue queue() {
        return queue;
    }

    public static void openScreen(Minecraft mc) {
        mc.gui.setScreen(new QueueScreen(mc.gui.screen()));
    }

    public static void init() {
        queue = new FileTaskQueue(FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("queue.json"));
        try {
            queue.load();
            LOG.info("Loaded task queue ({} waiting)", queue.size());
        } catch (Exception e) {
            LOG.warn("Could not load queue.json; starting with an empty queue", e);
        }
        V3Services.queue = queue;
        // "Now running" on the queue screen must name the queue task only while it is the one running.
        dev.buildingmod.macro.api.v4.V4Services.listeners.add(new dev.buildingmod.macro.api.v4.RunListener() {
            @Override
            public void started(Minecraft mc, dev.buildingmod.macro.api.action.MacroProgram program,
                                dev.buildingmod.macro.api.v4.BuildRun run, Start how) {
                if (how == Start.NEW && program != queue.current()) queue.clearCurrent();
            }
        });
        ScheduleInit.init();

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "queue"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.macrorecorder.open_queue",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
        dev.buildingmod.macro.SafeTick.end("queue", mc -> {
            while (openKey.consumeClick()) {
                if (mc.player != null) openScreen(mc);
            }
        });
    }
}
