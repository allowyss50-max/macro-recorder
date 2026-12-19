package dev.buildingmod.macro.homes;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * W6 entry: loads homes.json, sets {@link Services#routes}, registers the "record home" key (H).
 * Other modules (e.g. the settings screen) use {@link #recorder()} / {@link #store()} to start a home
 * recording or list/delete homes.
 */
public final class HomesInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private static HomeStore store;
    private static HomeRecorder recorder;
    private static HomeRoutePlanner planner;
    private static KeyMapping recordHomeKey;

    private HomesInit() {}

    public static HomeStore store() { return store; }
    public static HomeRecorder recorder() { return recorder; }
    public static HomeRoutePlanner planner() { return planner; }

    public static void init() {
        store = new HomeStore(FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("homes.json"));
        try {
            store.load();
            LOG.info("Loaded {} home(s)", store.all().size());
        } catch (Exception e) {
            LOG.warn("Could not load homes.json; starting with no homes", e);
        }
        recorder = new HomeRecorder(store);
        planner = new HomeRoutePlanner(store);
        Services.routes = planner;

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "homes"));
        recordHomeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.macrorecorder.record_home",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));

        ClientSendMessageEvents.COMMAND.register(command -> recorder.onCommand(command));
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            recorder.onScreenOpened(screen);
            ScreenEvents.remove(screen).register(recorder::onScreenRemoved);
            ScreenMouseEvents.beforeMouseClick(screen).register((s, event) ->
                    recorder.onMouseClick(client, s, event));
        });
        dev.buildingmod.macro.SafeTick.end("homes", HomesInit::onEndTick);
    }

    private static void onEndTick(Minecraft mc) {
        while (recordHomeKey.consumeClick()) {
            if (recorder.isActive()) recorder.cancel(mc, "");
            else recorder.start(mc, null);
        }
        recorder.tick(mc);
    }
}
