package dev.buildingmod.macro.coop.net;

import dev.buildingmod.macro.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * Game glue for the co-op node (the only class here that touches Minecraft). CoopInit (V9) calls
 * {@link #clientTick} every client tick; this starts the node when {@link Settings#coopEnabled} is on,
 * stops it when off, and feeds it the server, the player's position and a "still ticking" signal.
 */
public final class CoopNet {
    private CoopNet() {}

    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/coop");
    private static final long RETRY_MS = 15_000;

    private static volatile CoopNode node;
    private static long nextTry;
    private static String lastError;

    /** The running node, or null when co-op is off or could not start. */
    public static CoopNode node() {
        return node;
    }

    /** Why the node is not running (e.g. all 10 ports busy), or null. For the HUD/settings screen. */
    public static String lastError() {
        return lastError;
    }

    /**
     * @param serverKey address of the server this instance is on (same string on every instance), "" when not
     *                  in a world or in singleplayer
     */
    public static void clientTick(String serverKey) {
        if (!Settings.coopEnabled) {
            stop();
            return;
        }
        CoopNode n = node;
        if (n == null) {
            long now = System.currentTimeMillis();
            if (now < nextTry) return;
            nextTry = now + RETRY_MS;
            n = start();
            if (n == null) return;
        }
        n.markAlive();
        n.setServer(serverKey);
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p != null && mc.level != null) {
            BlockPos b = p.blockPosition();
            n.setPosition(b.getX(), b.getY(), b.getZ(), mc.level.dimension().identifier().toString());
        }
    }

    /** Closes the node (members release our claims at once). Safe to call any time. */
    public static void stop() {
        CoopNode n = node;
        node = null;
        nextTry = 0;
        if (n != null) n.close();
    }

    private static CoopNode start() {
        User user = Minecraft.getInstance().getUser();
        String name = user.getName();
        String uuid = String.valueOf(user.getProfileId());
        CoopNode n = new CoopNode(NodeConfig.defaults(name, uuid, Settings.coopPortBase));
        try {
            n.start();
            node = n;
            lastError = null;
            return n;
        } catch (IOException | RuntimeException e) {
            lastError = e.getMessage();
            LOG.warn("Co-op could not start: {}", e.getMessage());
            return null;
        }
    }
}
