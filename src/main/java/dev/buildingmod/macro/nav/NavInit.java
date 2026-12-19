package dev.buildingmod.macro.nav;

import dev.buildingmod.macro.api.Services;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** W5 entry: registers the Baritone navigator, or a stub that explains Baritone is missing. */
public final class NavInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/nav");

    private NavInit() {}

    public static void init() {
        if (FabricLoader.getInstance().isModLoaded("baritone")) {
            // Only touch Baritone classes when the mod is present.
            Services.navigator = new BaritoneNavigator();
            LOG.info("Navigation: Baritone");
        } else {
            Services.navigator = new MissingNavigator();
            LOG.warn("Navigation: Baritone not installed; short trips walk in a straight line");
        }
    }
}
