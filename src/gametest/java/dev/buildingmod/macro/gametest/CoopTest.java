package dev.buildingmod.macro.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.coop.net.CoopMessages;
import dev.buildingmod.macro.coop.net.CoopNet;
import dev.buildingmod.macro.coop.panel.TeamPanel;
import dev.buildingmod.macro.coop.panel.TeamPanelInit;
import dev.buildingmod.macro.coop.panel.TeamStatus;
import dev.buildingmod.macro.coop.net.CoopNode;
import dev.buildingmod.macro.coop.net.NodeConfig;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TEST_GUIDE part J (co-op) on a real dedicated server. The game client is one member; the other accounts
 * are co-op nodes in this JVM that speak the real wire protocol, follow the leader's plan, claim their
 * blocks and place them on the server (the way another game window would), so the split, the claims and
 * a member leaving mid-build are checked end to end. Several real game clients cannot run in one CI job.
 */
@SuppressWarnings("UnstableApiUsage")
public class CoopTest implements FabricClientGameTest {
    private static final int Y = -60;
    private static final BlockPos ORIGIN = new BlockPos(10, Y, 10);

    private ClientGameTestContext c;
    private TestDedicatedServerContext server;
    private MinecraftServer mcServer;
    private final List<FakeMember> fakes = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        c = context;
        try {
            Path seen = ConfigPaths.root().resolve("welcome_seen");
            Files.createDirectories(seen.getParent());
            Files.writeString(seen, "coop test");
        } catch (Exception ignored) {
        }
        Properties props = new Properties();
        props.setProperty("online-mode", "false");
        props.setProperty("spawn-protection", "0");
        try (TestDedicatedServerContext srv = context.worldBuilder().createServer(props)) {
            server = srv;
            mcServer = srv.computeOnServer(s -> s);
            try (TestDedicatedServerConnection conn = srv.connect()) {
                conn.waitForChunksRender();
                Kit.closeScreen(c);
                setUp();
                try {
                    run();
                } finally {
                    fakes.forEach(FakeMember::close);
                    c.runOnClient(mc -> Settings.coopEnabled = false);
                    c.waitTicks(5);
                }
            }
        } catch (Throwable t) {
            Checks.LOG.error("CoopTest stopped early", t);
            Checks.check("J", "the co-op test finished", () -> {
                throw new AssertionError("stopped early: " + t);
            });
        }
        Checks.write();
    }

    private void setUp() {
        cmd("gamerule doMobSpawning false");
        cmd("time set day");
        cmd("gamemode creative @a");
        cmd("fill 0 " + Y + " 0 24 " + (Y + 6) + " 24 minecraft:air");
        cmd("tp @a " + (ORIGIN.getX() - 3.5) + " " + Y + " " + (ORIGIN.getZ() + 1.5) + " -90 30");
        cmd("item replace entity @a hotbar.0 with minecraft:stone 64");
        cmd("item replace entity @a hotbar.1 with minecraft:oak_planks 64");
        cmd("item replace entity @a hotbar.2 with minecraft:oak_stairs 16");
        cmd("item replace entity @a hotbar.3 with minecraft:torch 16");
        // An earlier test (reconnect) may have left a task that resumes on joining localhost: stop it.
        c.waitTicks(40);
        c.runOnClient(mc -> {
            if (Services.executor.isRunning()) Services.executor.stop(mc, "co-op test setup");
        });
        c.waitTicks(10);
    }

    private void run() throws Exception {
        // The key the mod itself uses (a server on this computer is "lan:<port>", see ServerKey).
        String key = c.computeOnClient(dev.buildingmod.macro.coop.CoopInit::serverKey);
        String me = c.computeOnClient(mc -> mc.getUser().getName());
        Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                .resolve("macrorecorder").resolve("schematics").resolve("ci_hut.litematic");
        LitematicFixture.write(file);
        MacroProgram hut = V3Services.schematics.importFile(file, ORIGIN);

        Checks.check("J1", "Team up ON: the windows find each other, first = leader", () -> {
            Checks.expect(!key.isEmpty(), "the client reports no server address (getCurrentServer is empty), co-op can't group");
            c.runOnClient(mc -> Settings.coopEnabled = true);
            Checks.expect(Kit.waitUntil(c, 20 * 10, () -> V3Services.coop.isActive() && V3Services.coop.isLeader()),
                    "co-op did not start on the client (active=" + V3Services.coop.isActive() + ")");
            fakes.add(new FakeMember("Alt1", key, new BlockPos(ORIGIN.getX() + 12, Y, ORIGIN.getZ()), -1));
            fakes.add(new FakeMember("Alt2", key, new BlockPos(ORIGIN.getX(), Y, ORIGIN.getZ() + 12), -1));
            Checks.expect(Kit.waitUntil(c, 20 * 15, () -> V3Services.coop.members().size() == 3),
                    "members: " + V3Services.coop.members());
            List<String> m = V3Services.coop.members();
            Checks.expect(m.get(0).equals(me) && V3Services.coop.isLeader(), "leader should be " + me + ", members " + m);
            for (FakeMember f : fakes) {
                Checks.expect(me.equals(f.node.leaderName()), f.name + " sees leader " + f.node.leaderName());
            }
        });

        Checks.check("J2", "Leader presses P+S: everyone builds a different part, no block twice", () -> {
            Checks.expect(V3Services.coop.members().size() == 3, "no group from J1");
            c.runOnClient(mc -> Services.selected = hut);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start; " + Kit.messages(c));
            boolean done = Kit.waitUntil(c, 20 * 150, () -> !Kit.running() && fakes.stream().allMatch(f -> f.idle()));
            String msgs = Kit.messages(c);
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(done, "the build did not finish in time; messages: " + msgs);
            String bad = wrongBlocks(hut);
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad + "; messages: " + msgs);
            Set<String> a1 = fakes.get(0).placed, a2 = fakes.get(1).placed;
            Checks.expect(!a1.isEmpty() && !a2.isEmpty(), "a team-mate built nothing: Alt1 " + a1.size() + ", Alt2 " + a2.size());
            for (String k : a1) Checks.expect(!a2.contains(k), "Alt1 and Alt2 both placed " + k);
            int total = Kit.count(hut, a -> a instanceof MacroAction.PlaceBlock);
            Checks.expect(a1.size() + a2.size() < total, "the leader built nothing (team-mates placed all " + total + ")");
            Checks.LOG.info("[CHECK] J2 split: leader {}, Alt1 {}, Alt2 {}", total - a1.size() - a2.size(), a1.size(), a2.size());
        });

        Checks.check("J3", "A member presses P+S: only the leader can start", () -> {
            c.runOnClient(mc -> Settings.coopEnabled = false);
            c.waitTicks(10);
            Checks.expect(Kit.waitUntil(c, 20 * 15, () -> fakes.get(0).node.members().size() == 2), "client did not leave");
            c.runOnClient(mc -> Settings.coopEnabled = true);
            Checks.expect(Kit.waitUntil(c, 20 * 20, () -> V3Services.coop.members().size() == 3), "client did not rejoin: "
                    + V3Services.coop.members());
            Checks.expect(!V3Services.coop.isLeader(), "the client re-joined last but is leader: " + V3Services.coop.members());
            clear(hut);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            c.waitTicks(5);
            Checks.expect(!Kit.running(), "a member started the build");
            Checks.expect(Kit.told(c, "only the leader"), "no 'only the leader' message: " + Kit.messages(c));
        });

        Checks.check("J4", "A member closes mid-build: the others finish its part", () -> {
            // fresh group: the client first (leader), Alt1 normal, Alt2 leaves after 2 blocks
            fakes.forEach(FakeMember::close);
            fakes.clear();
            c.runOnClient(mc -> Settings.coopEnabled = false);
            c.waitTicks(10);
            clear(hut);
            c.runOnClient(mc -> Settings.coopEnabled = true);
            Checks.expect(Kit.waitUntil(c, 20 * 20, () -> V3Services.coop.isActive() && V3Services.coop.isLeader()),
                    "client is not leader again");
            fakes.add(new FakeMember("Alt1", key, new BlockPos(ORIGIN.getX() + 12, Y, ORIGIN.getZ()), -1));
            FakeMember quitter = new FakeMember("Alt2", key, new BlockPos(ORIGIN.getX(), Y, ORIGIN.getZ() + 12), 2);
            fakes.add(quitter);
            Checks.expect(Kit.waitUntil(c, 20 * 15, () -> V3Services.coop.members().size() == 3), "members: "
                    + V3Services.coop.members());
            c.runOnClient(mc -> Services.selected = hut);
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start; " + Kit.messages(c));
            Checks.expect(Kit.waitUntil(c, 20 * 60, () -> !quitter.node.isRunning()), "Alt2 never got to leave");
            boolean done = Kit.waitUntil(c, 20 * 150, () -> !Kit.running() && fakes.get(0).idle());
            String msgs = Kit.messages(c);
            Kit.combo(c, InputConstants.KEY_X);
            String bad = wrongBlocks(hut);
            Checks.expect(bad.isEmpty(), "Alt2's part was not finished: " + bad + (done ? "" : " (still running)")
                    + "; messages: " + msgs);
            Checks.expect(done, "the run did not end after the build was complete; messages: " + msgs);
        });

        Checks.check("J5", "A window without focus keeps building (no pause menu), the option comes back after", () -> {
            fakes.forEach(FakeMember::close);
            fakes.clear();
            c.runOnClient(mc -> Settings.coopEnabled = false);
            c.waitTicks(10);
            clear(hut);
            c.runOnClient(mc -> Settings.coopEnabled = true);
            Checks.expect(Kit.waitUntil(c, 20 * 20, () -> V3Services.coop.isActive() && V3Services.coop.isLeader()),
                    "client is not leader again");
            fakes.add(new FakeMember("Alt1", key, new BlockPos(ORIGIN.getX() + 12, Y, ORIGIN.getZ()), -1));
            Checks.expect(Kit.waitUntil(c, 20 * 15, () -> V3Services.coop.members().size() == 2), "members: "
                    + V3Services.coop.members());
            c.runOnClient(mc -> {
                mc.options.pauseOnLostFocus = true;   // the default for players (the test client turns it off)
                Services.selected = hut;
            });
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start; " + Kit.messages(c));
            c.runOnClient(mc -> windowActive(mc, false));   // another window got the focus
            String[] menu = {null};
            boolean done = Kit.waitUntil(c, 20 * 150, () -> {
                if (menu[0] == null && Kit.screen(c) != null) menu[0] = Kit.screenName(c);
                return !Kit.running() && fakes.get(0).idle();
            });
            boolean optionBack = c.computeOnClient(mc -> mc.options.pauseOnLostFocus);
            c.runOnClient(mc -> {
                windowActive(mc, true);
                mc.options.pauseOnLostFocus = false;
            });
            String msgs = Kit.messages(c);
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(menu[0] == null, "a menu opened in the unfocused window: " + menu[0]);
            Checks.expect(done, "the unfocused window did not finish its part; messages: " + msgs);
            String bad = wrongBlocks(hut);
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad);
            Checks.expect(optionBack, "'pause on lost focus' was not put back after the run");
        });

        Checks.check("J6", "Team panel (guide T3-T5, T7): every window listed with the leader, live build status, details, gone after closing", () -> {
            fakes.forEach(FakeMember::close);
            fakes.clear();
            c.runOnClient(mc -> Settings.coopEnabled = false);
            c.waitTicks(10);
            clear(hut);
            c.runOnClient(mc -> Settings.coopEnabled = true);
            Checks.expect(Kit.waitUntil(c, 20 * 20, () -> V3Services.coop.isActive() && V3Services.coop.isLeader()),
                    "client is not leader again");
            BlockPos altAt = new BlockPos(ORIGIN.getX() + 12, Y, ORIGIN.getZ());
            FakeMember alt = new FakeMember("Alt1", key, altAt, -1);
            fakes.add(alt);
            Checks.expect(Kit.waitUntil(c, 20 * 15, () -> V3Services.coop.members().size() == 2), "members: "
                    + V3Services.coop.members());
            // Alt1 sends its status once a second, like the mod in another window; it keeps what it hears.
            List<TeamStatus> heard = new CopyOnWriteArrayList<>();
            alt.node.on(TeamStatus.TYPE, (from, b) -> heard.add(TeamStatus.fromJson(from, b)));
            AtomicBoolean sending = new AtomicBoolean(true);
            Thread sender = new Thread(() -> {
                while (sending.get() && alt.node.isRunning()) {
                    TeamStatus st = new TeamStatus("Alt1", TeamStatus.State.IDLE, "Waiting (nothing to do)", -1, 0, 18, 20, 17,
                            altAt.getX(), altAt.getY(), altAt.getZ(), "minecraft:overworld", "minecraft:oak_planks", 30,
                            Map.of("minecraft:oak_planks", 64, "minecraft:torch", 16), System.currentTimeMillis());
                    alt.node.broadcast(TeamStatus.TYPE, st.toJson());
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }, "fake-team-status");
            sender.setDaemon(true);
            sender.start();
            try {
                // T3: the other window shows up within about 2 s, the client is the leader
                long t0 = System.currentTimeMillis();
                boolean listed = waitMs(6_000, () -> altStatus() != null);
                long tookMs = System.currentTimeMillis() - t0;
                Checks.expect(listed, "Alt1 is not in the team list after 6 s; others: " + c.computeOnClient(mc -> TeamPanelInit.panel().others()));
                Checks.LOG.info("[CHECK] J6 Alt1 listed after {} ms", tookMs);
                Checks.expect(tookMs <= 3_000, "Alt1 took " + tookMs + " ms to show up (guide: ~2 s)");
                Checks.expect(me.equals(c.computeOnClient(mc -> CoopNet.node().leaderName())), "the client is not shown as leader");
                Checks.expect(waitMs(3_000, () -> heard.stream().anyMatch(h -> h.player().equals(me))),
                        "Alt1 heard no status from the client");
                // T5: the details of the other window
                TeamStatus a = altStatus();
                TeamStatus self = c.computeOnClient(mc -> TeamPanelInit.panel().self());
                Checks.expect(a.x() == altAt.getX() && a.y() == altAt.getY() && a.z() == altAt.getZ(), "Alt1 at " + a.x() + " " + a.y() + " " + a.z());
                Checks.expect(a.health() == 18 && a.food() == 17 && a.freeSlots() == 30, "health/food/free: " + a.health() + " " + a.food() + " " + a.freeSlots());
                Checks.expect(Integer.valueOf(64).equals(a.items().get("minecraft:oak_planks")) && a.held().equals("minecraft:oak_planks"),
                        "items " + a.items() + ", held " + a.held());
                int d = a.distanceTo(self.x(), self.y(), self.z(), self.dimension());
                Checks.expect(d > 0, "distance to Alt1: " + d + " (self in " + self.dimension() + ")");
                // T4: the leader starts a build; the other window hears "Building", the progress and the blocks placed
                heard.clear();
                c.runOnClient(mc -> Services.selected = hut);
                Kit.clearMessages(c);
                Kit.combo(c, InputConstants.KEY_S);
                Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start; " + Kit.messages(c));
                boolean done = Kit.waitUntil(c, 20 * 150, () -> !Kit.running() && alt.idle());
                Kit.combo(c, InputConstants.KEY_X);
                Checks.expect(done, "the build did not finish; messages: " + Kit.messages(c));
                List<TeamStatus> mine = heard.stream().filter(h -> h.player().equals(me)).toList();
                Checks.expect(mine.stream().anyMatch(h -> h.state() == TeamStatus.State.BUILDING && h.activity().startsWith("Building")
                        && h.progress() >= 0), "Alt1 never heard \"Building\" with a progress: "
                        + mine.stream().map(h -> h.state() + " " + h.activity() + " " + h.progress()).toList());
                Checks.expect(mine.stream().anyMatch(h -> h.placed() > 0), "\"Blocks placed this build\" never went up");
                // T7: Alt1 closes; it leaves the list within ~10 s
                sending.set(false);
                alt.close();
                t0 = System.currentTimeMillis();
                boolean gone = waitMs(15_000, () -> altStatus() == null);
                tookMs = System.currentTimeMillis() - t0;
                Checks.expect(gone, "Alt1 is still listed 15 s after closing");
                Checks.LOG.info("[CHECK] J6 Alt1 gone after {} ms", tookMs);
                Checks.expect(tookMs <= 11_000, "Alt1 took " + tookMs + " ms to leave the list (guide: ~10 s)");
            } finally {
                sending.set(false);
            }
        });
    }

    /** Alt1's last status as the client's team panel has it, or null. */
    private TeamStatus altStatus() {
        return c.computeOnClient(mc -> {
            for (TeamPanel.Received r : TeamPanelInit.panel().others()) if (r.status().player().equals("Alt1")) return r.status();
            return null;
        });
    }

    /** Waits up to ms of real time for cond (checked once a tick). */
    private boolean waitMs(long ms, java.util.function.BooleanSupplier cond) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            try {
                if (cond.getAsBoolean()) return true;
            } catch (RuntimeException ignored) {
            }
            c.waitTick();
        }
        return cond.getAsBoolean();
    }

    // ---- helpers -----------------------------------------------------------------------------------

    /** Like the window losing / getting the focus (Minecraft's windowActive flag, read by the pause-on-lost-focus check). */
    private static void windowActive(net.minecraft.client.Minecraft mc, boolean active) {
        // 26.3 keeps the focus flag on the window object (Minecraft itself has none any more).
        StringBuilder seen = new StringBuilder();
        for (Object o : new Object[]{mc, mc.getWindow()}) {
            for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (f.getType() != boolean.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                    seen.append(k.getSimpleName()).append('.').append(f.getName()).append(' ');
                    if (n.equals("windowactive") || n.equals("focused") || n.equals("isfocused") || n.equals("windowfocused")) {
                        try {
                            f.setAccessible(true);
                            f.setBoolean(o, active);
                            return;
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError("cannot set " + f.getName() + ": " + e);
                        }
                    }
                }
            }
        }
        throw new AssertionError("no focus flag on Minecraft or its window; boolean fields: " + seen);
    }

    private void cmd(String command) {
        server.runCommand(command);
    }

    private void clear(MacroProgram p) {
        cmd("fill " + ORIGIN.getX() + " " + Y + " " + ORIGIN.getZ() + " " + (ORIGIN.getX() + 2) + " " + (Y + 2) + " "
                + (ORIGIN.getZ() + 2) + " minecraft:air");
        c.waitTicks(5);
    }

    /** Every PlaceBlock of the program is the right block in the server world; "" when all are. */
    private String wrongBlocks(MacroProgram p) {
        StringBuilder bad = new StringBuilder();
        for (int s = 0; s < p.segments().size(); s++) {
            var pl = p.placements().get(s);
            for (MacroAction a : p.segments().get(s).actions()) {
                if (!(a instanceof MacroAction.PlaceBlock pb)) continue;
                BlockPos w = pl.toWorld(pb.rel());
                String want = BlockIds.baseId(pb.blockId());
                String got = server.computeOnServer(sv -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getKey(sv.overworld().getBlockState(w).getBlock()).toString());
                if (!got.equals(want)) bad.append(w.toShortString()).append('=').append(got).append(' ');
            }
        }
        return bad.toString();
    }

    /**
     * Another account's game window, reduced to what co-op sees of it: a node on the same server that follows
     * the leader's plan, claims each of its blocks, places it on the server and marks it done.
     * quitAfter >= 0: closes (like closing the window) after that many blocks.
     */
    private final class FakeMember {
        final String name;
        final CoopNode node;
        final Set<String> placed = ConcurrentHashMap.newKeySet();
        private volatile MacroProgram program;
        private volatile List<int[]> queue = List.of();
        private volatile boolean started;
        private volatile boolean busy;
        private final int quitAfter;
        private final Thread worker;

        FakeMember(String name, String serverKey, BlockPos at, int quitAfter) throws Exception {
            this.name = name;
            this.quitAfter = quitAfter;
            node = new CoopNode(NodeConfig.defaults(name, "", Settings.coopPortBase));
            node.on(CoopMessages.PROGRAM, (from, b) -> {
                program = ProgramCodec.decode(b.get("program").getAsString());
                node.beginRun(b.get("runId").getAsString());
                queue = List.of();
            });
            node.on(CoopMessages.PLAN, (from, b) -> {
                JsonObject qs = b.getAsJsonObject("queues");
                List<int[]> q = new ArrayList<>();
                if (qs.has(name)) {
                    for (var el : qs.getAsJsonArray(name)) {
                        JsonArray a = el.getAsJsonArray();
                        q.add(new int[]{a.get(0).getAsInt(), a.get(1).getAsInt()});
                    }
                }
                queue = q;
            });
            node.on(CoopMessages.START, (from, b) -> started = true);
            node.start();
            node.setServer(serverKey);
            node.setPosition(at.getX(), at.getY(), at.getZ(), "minecraft:overworld");
            worker = new Thread(this::work, "fake-coop-" + name);
            worker.setDaemon(true);
            worker.start();
        }

        /** Nothing of its queue is left to do (or it has left). */
        boolean idle() {
            if (!node.isRunning()) return true;
            if (busy) return false;
            for (int[] j : queue) if (!node.isDone(j[0], j[1])) return false;
            return true;
        }

        private void work() {
            try {
                while (node.isRunning()) {
                    node.markAlive();
                    MacroProgram p = program;
                    if (p != null && started) {
                        for (int[] j : queue) {
                            if (!node.isRunning()) return;
                            node.markAlive();
                            if (node.isDone(j[0], j[1]) || node.handledByOther(j[0], j[1])) continue;
                            busy = true;
                            if (!node.claim(j[0], j[1])) {
                                busy = false;
                                continue;
                            }
                            MacroAction a = p.segments().get(j[0]).actions().get(j[1]);
                            if (a instanceof MacroAction.PlaceBlock pb) {
                                BlockPos w = p.placements().get(j[0]).toWorld(pb.rel());
                                String cmd = "setblock " + w.getX() + " " + w.getY() + " " + w.getZ() + " " + pb.blockId();
                                mcServer.executeBlocking(() -> mcServer.getCommands()
                                        .performPrefixedCommand(mcServer.createCommandSourceStack(), cmd));
                                placed.add(w.toShortString());
                            }
                            Thread.sleep(250); // about as fast as a player
                            node.markDone(j[0], j[1]);
                            busy = false;
                            if (quitAfter >= 0 && placed.size() >= quitAfter) {
                                close();
                                return;
                            }
                        }
                    }
                    Thread.sleep(100);
                }
            } catch (InterruptedException ignored) {
            } catch (RuntimeException e) {
                Checks.LOG.error("fake co-op member {} failed", name, e);
            } finally {
                busy = false;
            }
        }

        void close() {
            node.close();
        }
    }
}
