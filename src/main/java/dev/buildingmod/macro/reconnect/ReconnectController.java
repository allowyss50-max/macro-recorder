package dev.buildingmod.macro.reconnect;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Auto-reconnect after a kick / lost connection (the "disconnected" screen appears), with
 * exponential backoff and a cancel button on that screen; and per-server proxy-lobby detection
 * that sends the rejoin command. After a rejoin that interrupted a task, signals resume through
 * {@link ReconnectEvents}. Quitting from the pause menu never shows the disconnected screen, so it
 * never triggers a reconnect.
 */
final class ReconnectController {
    static final Logger LOG = LoggerFactory.getLogger("macrorecorder/reconnect");
    /** In a normal world this long before resume is signalled (chunks load, proxies settle). */
    private static final int STABLE_TICKS = 100;
    /** Wait between rejoin commands while still in the lobby. */
    private static final int COMMAND_RETRY_TICKS = 15 * 20;
    private static final int MAX_COMMANDS = 10;
    /** Connected this long without trouble = attempt counter back to 0. */
    private static final int RESET_ATTEMPTS_TICKS = 60 * 20;

    private ReconnectController() {}

    // last known state while connected
    private static ServerData lastServer;
    private static float lastHealth = 20f;
    private static boolean executorWasRunning;

    // recovery
    private static boolean interrupted;
    private static int attempts;
    private static int connectedTicks;

    // countdown on the disconnected screen
    private static Screen countdownScreen;
    private static Button countdownButton;
    private static int countdownTicks;
    private static int countdownAge;

    // lobby
    private static ClientLevel seenLevel;
    private static int stableTicks;
    private static boolean chatLobby;
    private static String tabHeader = "";
    private static int lobbyTicks;
    private static int commandsSent;
    private static int nextCommandAt;

    // ---------------------------------------------------------------- events

    static void onJoin(Minecraft mc) {
        ServerData d = mc.getCurrentServer();
        if (d != null) lastServer = d;
        connectedTicks = 0;
        tabHeader = "";
        chatLobby = false;
        resetLobby();
    }

    static void onTabHeader(Component header) {
        tabHeader = header == null ? "" : header.getString();
    }

    static void onGameMessage(Component message) {
        ServerRule rule = currentRule(Minecraft.getInstance());
        if (rule != null && rule.detect == ServerRule.Detect.CHAT_LINE
                && ReconnectLogic.matches(rule.pattern, ReconnectLogic.stripFormatting(message.getString()))) {
            chatLobby = true;
        }
    }

    static void onScreenInit(Minecraft mc, Screen screen) {
        if (!(screen instanceof DisconnectedScreen)) return;
        if (screen == countdownScreen) { // re-init after a resize: put the button back
            addCountdownButton(screen);
            return;
        }
        String reason = reasonOf(screen);
        boolean wanted = Settings.autoReconnect && lastServer != null
                && ReconnectLogic.shouldReconnect(reason, lastHealth);
        ReconnectLogic.AccountProblem problem = ReconnectLogic.accountProblem(reason);
        if (problem != null) {
            LOG.warn("Kicked for an account problem ({}): {}", problem, problem.hint);
            addHint(mc, screen, problem);
        }
        if (!wanted) {
            LOG.info("Not reconnecting (auto={}, server={}, reason='{}')", Settings.autoReconnect,
                    lastServer == null ? "-" : lastServer.ip, reason);
            giveUp();
            return;
        }
        if (attempts >= ReconnectLogic.MAX_ATTEMPTS) {
            LOG.info("Giving up after {} reconnect attempts", attempts);
            giveUp();
            return;
        }
        if (!ReconnectEvents.isRecovering()) interrupted = executorWasRunning;
        ReconnectEvents.setRecovering(true);
        attempts++;
        countdownTicks = ReconnectLogic.backoffSeconds(Settings.reconnectDelaySeconds, attempts) * 20;
        countdownScreen = screen;
        countdownAge = 0;
        addCountdownButton(screen);
        LOG.info("Disconnected ('{}'): reconnecting to {} in {} s (attempt {})", reason, lastServer.ip,
                countdownTicks / 20, attempts);
    }

    // ---------------------------------------------------------------- tick

    static void tick(Minecraft mc) {
        if (countdownScreen != null) tickCountdown(mc);
        if (mc.player == null || mc.level == null) {
            seenLevel = null;
            return;
        }
        lastHealth = mc.player.getHealth();
        executorWasRunning = Services.executor != null && Services.executor.isRunning();
        if (++connectedTicks == RESET_ATTEMPTS_TICKS) attempts = 0;

        if (mc.level != seenLevel) { // joined, respawned or switched server behind a proxy
            seenLevel = mc.level;
            stableTicks = 0;
            if (commandsSent > 0) chatLobby = false;
        }

        ServerRule rule = currentRule(mc);
        boolean lobby = rule != null && isLobby(mc, rule);
        ReconnectEvents.setInLobby(lobby);
        if (lobby) {
            stableTicks = 0;
            if (!ReconnectEvents.isRecovering()) {
                interrupted = executorWasRunning;
                ReconnectEvents.setRecovering(true);
                LOG.info("Lobby detected on {} ({})", rule.address, rule.detect.label);
            }
            tickLobby(mc, rule);
            return;
        }
        lobbyTicks = 0;
        commandsSent = 0;
        if (ReconnectEvents.isRecovering() && ++stableTicks >= STABLE_TICKS) {
            LOG.info("Rejoined {}; {}", lastServer == null ? "server" : lastServer.ip,
                    interrupted ? "signalling resume" : "no task was running");
            if (interrupted) ReconnectEvents.signalResume();
            else ReconnectEvents.setRecovering(false);
            interrupted = false;
        } else if (ReconnectEvents.isRecovering()) {
            ReconnectEvents.setStatus("Rejoined, resuming in " + ((STABLE_TICKS - stableTicks) / 20 + 1) + " s");
        }
    }

    private static void tickLobby(Minecraft mc, ServerRule rule) {
        lobbyTicks++;
        String cmd = ReconnectLogic.commandWithoutSlash(rule.rejoinCommand);
        if (cmd.isEmpty()) {
            ReconnectEvents.setStatus("In the lobby (no rejoin command set)");
            return;
        }
        if (commandsSent >= MAX_COMMANDS) {
            ReconnectEvents.setStatus("Still in the lobby after " + MAX_COMMANDS + " tries");
            return;
        }
        int sendAt = commandsSent == 0 ? rule.delaySeconds * 20 : nextCommandAt;
        if (lobbyTicks < sendAt) {
            ReconnectEvents.setStatus("In the lobby, sending /" + cmd + " in " + ((sendAt - lobbyTicks) / 20 + 1) + " s");
            return;
        }
        if (mc.getConnection() == null) return;
        LOG.info("In the lobby: sending /{}", cmd);
        mc.getConnection().sendCommand(cmd);
        commandsSent++;
        nextCommandAt = lobbyTicks + COMMAND_RETRY_TICKS;
        ReconnectEvents.setStatus("In the lobby, sent /" + cmd);
    }

    private static void tickCountdown(Minecraft mc) {
        // The player clicked away (a few ticks of grace while the screen is being set).
        if (++countdownAge > 5 && mc.gui.screen() != countdownScreen) {
            LOG.info("Reconnect cancelled: the disconnected screen was closed");
            countdownScreen = null;
            giveUp();
            return;
        }
        countdownTicks--;
        if (countdownTicks % 20 == 0 || countdownTicks <= 0) updateButton();
        if (countdownTicks > 0) return;
        countdownScreen = null;
        connect(mc, lastServer);
    }

    // ---------------------------------------------------------------- helpers

    static ServerRule currentRule(Minecraft mc) {
        ServerData d = mc.getCurrentServer();
        return d == null ? null : ReconnectConfig.find(d.ip);
    }

    static boolean isLobby(Minecraft mc, ServerRule rule) {
        String text = currentText(mc, rule.detect);
        if (rule.detect == ServerRule.Detect.CHAT_LINE) return chatLobby;
        return text != null && ReconnectLogic.matches(rule.pattern, ReconnectLogic.stripFormatting(text));
    }

    /** What the detector looks at right now; shown in the settings screen so the pattern is easy to write. */
    static String currentText(Minecraft mc, ServerRule.Detect detect) {
        if (mc.level == null) return null;
        return switch (detect) {
            case OFF, CHAT_LINE -> null;
            case SCOREBOARD_TITLE -> {
                Objective o = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
                yield o == null ? "" : o.getDisplayName().getString();
            }
            case TAB_HEADER -> tabHeader;
            case DIMENSION -> mc.level.dimension().identifier().toString();
        };
    }

    private static void resetLobby() {
        lobbyTicks = 0;
        commandsSent = 0;
        stableTicks = 0;
    }

    private static void giveUp() {
        countdownScreen = null;
        countdownButton = null;
        interrupted = false;
        ReconnectEvents.setRecovering(false);
        ReconnectEvents.setInLobby(false);
    }

    private static void addCountdownButton(Screen screen) {
        countdownButton = Button.builder(Component.literal(""), b -> {
            LOG.info("Reconnect cancelled by the player");
            countdownScreen = null;
            attempts = 0;
            giveUp();
            b.visible = false;
        }).bounds(screen.width / 2 - 100, screen.height - 30, 200, 20).build();
        Screens.getWidgets(screen).add(countdownButton);
        updateButton();
    }

    private static void updateButton() {
        if (countdownButton == null) return;
        int s = Math.max(0, (countdownTicks + 19) / 20);
        String text = "Reconnecting in " + s + " s (attempt " + attempts + ") - click to cancel";
        countdownButton.setMessage(Component.literal(text));
        ReconnectEvents.setStatus("Reconnecting in " + s + " s (attempt " + attempts + ")");
    }

    /** The disconnect reason shown on the screen (all its text fields joined). */
    private static String reasonOf(Screen screen) {
        StringBuilder sb = new StringBuilder();
        for (Class<?> c = screen.getClass(); c != null && c != Screen.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(screen);
                    if (v instanceof Component comp) appendReason(sb, comp);
                    else if (v instanceof Record r) { // e.g. DisconnectionDetails(reason, ...)
                        for (var rc : r.getClass().getRecordComponents()) {
                            Object x = rc.getAccessor().invoke(r);
                            if (x instanceof Component comp) appendReason(sb, comp);
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // inaccessible field: skip
                }
            }
        }
        return sb.toString().trim();
    }

    /** The text plus its translation keys, so reason checks work whatever language the game uses. */
    private static void appendReason(StringBuilder sb, Component comp) {
        sb.append(comp.getString()).append(' ');
        appendKeys(sb, comp, 0);
    }

    private static void appendKeys(StringBuilder sb, Component comp, int depth) {
        if (comp == null || depth > 8) return;
        if (comp.getContents() instanceof TranslatableContents t) {
            sb.append('[').append(t.getKey()).append("] ");
            for (Object arg : t.getArgs()) {
                if (arg instanceof Component c) appendKeys(sb, c, depth + 1);
            }
        }
        for (Component sibling : comp.getSiblings()) appendKeys(sb, sibling, depth + 1);
    }

    /** Explains an account kick on the disconnected screen (reconnecting would only loop). */
    private static void addHint(Minecraft mc, Screen screen, ReconnectLogic.AccountProblem problem) {
        Component text = Component.literal("[Macro Recorder] " + problem.hint).withStyle(ChatFormatting.YELLOW);
        StringWidget w = new StringWidget(0, screen.height - 30, screen.width, 20, text, mc.font);
        Screens.getWidgets(screen).add(w);
    }

    /**
     * Same as clicking the server in the list. ConnectScreen.startConnecting's parameter list changes
     * between versions, so the call is built from its own signature.
     */
    private static void connect(Minecraft mc, ServerData server) {
        LOG.info("Reconnecting to {}", server.ip);
        ReconnectEvents.setStatus("Connecting to " + server.ip);
        Screen parent = new JoinMultiplayerScreen(new TitleScreen());
        ServerAddress address = ServerAddress.parseString(server.ip);
        for (Method m : ConnectScreen.class.getMethods()) {
            if (!m.getName().equals("startConnecting") || !Modifier.isStatic(m.getModifiers())) continue;
            Class<?>[] types = m.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> t = types[i];
                if (t == Screen.class) args[i] = parent;
                else if (t == Minecraft.class) args[i] = mc;
                else if (t == ServerAddress.class) args[i] = address;
                else if (t == ServerData.class) args[i] = server;
                else if (t == boolean.class) args[i] = false;
                else args[i] = null;
            }
            try {
                m.invoke(null, args);
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.warn("Reconnect failed", e);
            }
        }
        LOG.warn("ConnectScreen.startConnecting not found; cannot reconnect");
        giveUp();
    }
}
