package dev.buildingmod.macro.coop;

import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.coop.net.CoopNet;
import dev.buildingmod.macro.coop.plan.CoopService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/** V8 transport + V9 work split. Sets V3Services.coop and drives the co-op node every client tick. */
public final class CoopInit {
    private CoopInit() {}

    public static void init() {
        V3Services.coop = CoopService.INSTANCE;
        // Runs keep going at full speed in windows without focus (co-op = several windows, only one focused).
        dev.buildingmod.macro.coop.background.BackgroundRun.init();
        dev.buildingmod.macro.SafeTick.end("coop", mc -> {
            CoopNet.clientTick(serverKey(mc));
            CoopService.INSTANCE.attach(CoopNet.node());
        });
    }

    /**
     * Same string on every instance on the same server; "" outside multiplayer. A world opened to LAN counts: its
     * host and every window that joined it get "lan:&lt;port&gt;" (see {@link ServerKey}).
     */
    public static String serverKey(Minecraft mc) {
        if (mc.level == null) return "";
        int lanPort = -1;
        net.minecraft.client.server.IntegratedServer host = mc.getSingleplayerServer();
        if (host != null && host.isPublished()) lanPort = host.getPort();
        ServerData s = mc.getCurrentServer();
        return ServerKey.of(lanPort, s == null ? null : s.ip, ServerKey::isThisComputer);
    }
}
