package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.reconnect.ReconnectConfig;
import dev.buildingmod.macro.reconnect.ReconnectEvents;
import dev.buildingmod.macro.reconnect.ServerRule;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;

/**
 * I1–I3 on a real local server: join, start a looping task, get kicked, and check that the mod
 * joins again by itself and the task goes on.
 */
@SuppressWarnings("UnstableApiUsage")
public class ReconnectTest implements FabricClientGameTest {
    /** The "Right now: … → lobby / not the lobby" line of the open Reconnect screen. */
    private static String previewOf(ClientGameTestContext c) {
        return c.computeOnClient(mc -> {
            if (!(mc.gui.screen() instanceof dev.buildingmod.macro.reconnect.ReconnectScreen s)) return "(no Reconnect screen)";
            try {
                java.lang.reflect.Method cur = s.getClass().getDeclaredMethod("current");
                cur.setAccessible(true);
                Object rule = cur.invoke(s);
                java.lang.reflect.Method pv = s.getClass().getDeclaredMethod("preview", ServerRule.class);
                pv.setAccessible(true);
                return (String) pv.invoke(s, rule);
            } catch (ReflectiveOperationException e) {
                return "(could not read: " + e + ")";
            }
        });
    }

    /** The walking loop recorded in I3, reused by I4 and G6. */
    private static MacroProgram walkLoop;

    @Override
    public void runTest(ClientGameTestContext c) {
        // "Continue your build?" from an earlier test would open on join and pause the world.
        dev.buildingmod.macro.api.Settings.offerResume = false;
        boolean keepAuto = Settings.autoReconnect;
        int keepDelay = Settings.reconnectDelaySeconds;
        Settings.autoReconnect = true;
        Settings.reconnectDelaySeconds = 2;
        try (TestDedicatedServerContext server = c.worldBuilder().createServer()) {
            Checks.check("I1", "Multiplayer screen: Reconnect rules button opens the Reconnect screen", () -> {
                c.setScreen(() -> new net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen(
                        new net.minecraft.client.gui.screens.TitleScreen()));
                c.waitTicks(5);
                Kit.click(c, "Reconnect rules");
                Checks.expect(Kit.screenName(c).equals("ReconnectScreen"), "the button opened " + Kit.screenName(c));
                c.takeScreenshot("feature-i1-reconnect-from-multiplayer");
                Kit.click(c, "✔ Done");
                Checks.expect(Kit.screenName(c).equals("JoinMultiplayerScreen"), "Done went to " + Kit.screenName(c));
                c.setScreen(() -> new net.minecraft.client.gui.screens.TitleScreen());
                c.waitTicks(2);
            });
            TestDedicatedServerConnection conn = server.connect();
            try {
                c.waitTicks(20);
            c.setScreen(() -> null); // a join screen would pause the world
            conn.waitForChunksRender();
                c.waitTicks(20);
                Checks.check("I1", "Reconnect screen opens while on a server", () -> {
                    c.setScreen(() -> new dev.buildingmod.macro.reconnect.ReconnectScreen(null));
                    c.waitTicks(5);
                    c.takeScreenshot("feature-i1-reconnect-on-server");
                    Kit.closeScreen(c);
                });
                Checks.check("I2", "This server + lobby words: \"Right now\" updates live", () -> {
                    c.setScreen(() -> new dev.buildingmod.macro.reconnect.ReconnectScreen(null));
                    c.waitTicks(3);
                    int before = c.computeOnClient(mc -> ReconnectConfig.servers().size());
                    Kit.click(c, "✚ This");
                    ServerRule r = c.computeOnClient(mc -> ReconnectConfig.servers().isEmpty() ? null
                            : ReconnectConfig.servers().get(ReconnectConfig.servers().size() - 1));
                    String ip = c.computeOnClient(mc -> mc.getCurrentServer().ip);
                    Checks.expect(r != null && ReconnectConfig.servers().size() == before + 1 && ip.equals(r.address),
                            "This server did not add " + ip + " (rules: " + ReconnectConfig.servers().size() + ")");
                    try {
                        // Off, so the live check below does not send the player anywhere; the preview still works.
                        Kit.click(c, "✔ On");
                        Checks.expect(!r.enabled, "the On/Off button did not turn the rule off");
                        Checks.expect(Kit.hasButton(c, "Detect: Scoreboard title"), "Detect is not on Scoreboard title: " + Kit.labels(c));
                        server.runCommand("scoreboard objectives add i2board dummy \"Main Lobby\"");
                        server.runCommand("scoreboard objectives setdisplay sidebar i2board");
                        Kit.type(c, 2, "lobby|hub"); // text boxes: delay, address, lobby words, command, wait
                        boolean lobby = Kit.waitUntil(c, 40, () -> previewOf(c).endsWith("✔ lobby"));
                        Checks.expect(lobby, "with \"lobby|hub\" it says: " + previewOf(c));
                        Checks.expect(previewOf(c).contains("Main Lobby"), "does not show the sidebar title: " + previewOf(c));
                        Kit.type(c, 2, "survival");
                        Checks.expect(previewOf(c).endsWith("not the lobby"), "with \"survival\" it says: " + previewOf(c));
                        c.takeScreenshot("feature-i2-lobby-words");
                    } finally {
                        server.runCommand("scoreboard objectives setdisplay sidebar");
                        server.runCommand("scoreboard objectives remove i2board");
                        if (Kit.screenName(c).equals("ReconnectScreen") && Kit.hasButton(c, "✖ Delete")) Kit.click(c, "✖ Delete");
                        c.runOnClient(mc -> ReconnectConfig.servers().remove(r));
                        Kit.closeScreen(c);
                    }
                });
                Checks.check("I3", "kicked during a task: joins again and goes on", () -> {
                    server.runCommand("gamemode creative @a");
                    c.runOnClient(mc -> MacroServices.capture.start(mc));
                    c.runOnClient(mc -> mc.options.keyUp.setDown(true));
                    c.waitTicks(10);
                    c.runOnClient(mc -> mc.options.keyUp.setDown(false));
                    c.runOnClient(mc -> mc.options.keyDown.setDown(true));
                    c.waitTicks(10);
                    c.runOnClient(mc -> mc.options.keyDown.setDown(false));
                    Recording rec = c.computeOnClient(mc -> MacroServices.capture.stop());
                    Checks.expect(rec != null && !rec.isEmpty(), "could not record on the server");
                    MacroProgram p = c.computeOnClient(mc -> Services.extractor.programFor(rec));
                    walkLoop = p;
                    c.runOnClient(mc -> {
                        ((ActionExecutor) Services.executor).setLoop(true);
                        Services.executor.start(mc, p);
                    });
                    c.waitTicks(20);
                    Checks.expect(Kit.waitUntil(c, 5, Kit::running), "task did not start on the server");
                    server.runCommand("kick @a Test kick");
                    boolean gone = Kit.waitUntil(c, 100, () -> ReconnectEvents.isRecovering()
                            || c.computeOnClient(mc -> mc.level == null));
                    Checks.expect(gone, "was not kicked");
                    boolean back = Kit.waitUntil(c, 20 * 40, () -> {
                        return c.computeOnClient(mc -> mc.player != null && mc.level != null) && !ReconnectEvents.isRecovering();
                    });
                    c.takeScreenshot("feature-i3-after-reconnect");
                    Checks.expect(back, "did not join again in 40 s; status: " + ReconnectEvents.status()
                            + "; screen: " + Kit.screenName(c));
                    boolean goes = Kit.waitUntil(c, 20 * 5, () -> Kit.running() && !Services.executor.isPaused());
                    String why = Services.executor.lastStopReason();
                    c.runOnClient(mc -> {
                        ((ActionExecutor) Services.executor).setLoop(false);
                        if (Kit.running()) Services.executor.stop(mc, "test done");
                    });
                    Checks.expect(goes, "the task did not go on after joining again (stop reason: " + why + ")");
                });
                Checks.check("I4", "sent to the lobby: types the go-back command and goes on", () -> {
                    Checks.expect(walkLoop != null, "no task from I3");
                    server.runCommand("scoreboard objectives add rejoin trigger");
                    server.runCommand("scoreboard players enable @a rejoin");
                    server.runCommand("scoreboard objectives add lobbyboard dummy \"Lobby\"");
                    ServerRule rule = c.computeOnClient(mc -> {
                        ServerRule r = new ServerRule(mc.getCurrentServer().ip);
                        r.detect = ServerRule.Detect.SCOREBOARD_TITLE;
                        r.pattern = "lobby";
                        r.rejoinCommand = "/trigger rejoin";
                        r.delaySeconds = 1;
                        ReconnectConfig.servers().add(r);
                        return r;
                    });
                    try {
                        startLoop(c);
                        Checks.expect(Kit.waitUntil(c, 40, Kit::running), "task did not start");
                        // the proxy "moves" the player to the lobby: its sidebar says Lobby
                        server.runCommand("scoreboard objectives setdisplay sidebar lobbyboard");
                        boolean seen = Kit.waitUntil(c, 20 * 5, () -> ReconnectEvents.inLobby() && Services.executor.isPaused());
                        Checks.expect(seen, "lobby not noticed or task not paused (inLobby=" + ReconnectEvents.inLobby()
                                + ", paused=" + Services.executor.isPaused() + ")");
                        boolean sent = Kit.waitUntil(c, 20 * 10, () -> rejoinScore(server) >= 1);
                        Checks.expect(sent, "the go-back command was not sent; status: " + ReconnectEvents.status());
                        // back on the game server: no lobby sidebar any more
                        server.runCommand("scoreboard objectives setdisplay sidebar");
                        boolean goes = Kit.waitUntil(c, 20 * 15, () -> Kit.running() && !Services.executor.isPaused()
                                && !ReconnectEvents.isRecovering());
                        String why = Services.executor.lastStopReason();
                        Checks.expect(goes, "the task did not go on after leaving the lobby (status: "
                                + ReconnectEvents.status() + ", stop reason: " + why + ")");
                    } finally {
                        c.runOnClient(mc -> {
                            ReconnectConfig.servers().remove(rule);
                            ((ActionExecutor) Services.executor).setLoop(false);
                            if (Kit.running()) Services.executor.stop(mc, "test done");
                        });
                    }
                });
                // Last, because it leaves the server for good.
                Checks.check("G6", "below 1 heart during a task: leaves the world and says why", () -> {
                    Checks.expect(walkLoop != null, "no task from I3");
                    server.runCommand("gamemode survival @a");
                    server.runCommand("effect clear @a");
                    startLoop(c);
                    Checks.expect(Kit.waitUntil(c, 40, Kit::running), "task did not start");
                    server.runCommand("damage @p 19");
                    boolean left = Kit.waitUntil(c, 20 * 5, () -> c.computeOnClient(mc -> mc.level == null));
                    c.waitTicks(10);
                    c.takeScreenshot("feature-g6-low-health");
                    Checks.expect(left, "still in the world with "
                            + c.computeOnClient(mc -> mc.player == null ? -1f : mc.player.getHealth()) + " HP");
                    Checks.expect(Kit.screenName(c).contains("Disconnected") || Kit.screenName(c).contains("Alert"),
                            "no screen that says why: " + Kit.screenName(c));
                });
                Checks.check("I5", "after leaving at low health it does not reconnect", () -> {
                    c.waitTicks(20 * 8);
                    boolean back = c.computeOnClient(mc -> mc.player != null);
                    Checks.expect(!back, "joined the server again after the low-health exit");
                    Checks.expect(!ReconnectEvents.isRecovering(), "still trying to reconnect: " + ReconnectEvents.status());
                });
            } finally {
                try {
                    conn.close();
                } catch (Throwable t) {
                    Checks.LOG.warn("closing the connection after the reconnect test", t);
                }
            }
        } catch (Throwable t) {
            Checks.check("I3", "reconnect test ran", () -> {
                throw new AssertionError("reconnect test crashed: " + t);
            });
        } finally {
            Settings.autoReconnect = keepAuto;
            Settings.reconnectDelaySeconds = keepDelay;
        }
        c.runOnClient(mc -> {
            if (mc.level == null && !(mc.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen)) {
                mc.gui.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
            }
        });
        Checks.write();
        Checks.LOG.info("[CHECK] failed: {}", Checks.failedIds());
        // Failed checks don't fail the job: the report (job summary + media release) lists them, so
        // work in progress on one part never blocks the others. Crashes still fail the job.
    }

    private static void startLoop(ClientGameTestContext c) {
        c.runOnClient(mc -> {
            ((ActionExecutor) Services.executor).setLoop(true);
            Services.executor.start(mc, walkLoop);
        });
        c.waitTicks(10);
    }

    private static int rejoinScore(TestDedicatedServerContext server) {
        return server.computeOnServer(s -> {
            var sb = s.getScoreboard();
            var o = sb.getObjective("rejoin");
            if (o == null || s.getPlayerList().getPlayers().isEmpty()) return -1;
            var info = sb.getPlayerScoreInfo(s.getPlayerList().getPlayers().get(0), o);
            return info == null ? 0 : info.value();
        });
    }
}
