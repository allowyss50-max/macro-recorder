package dev.buildingmod.macro.coop.net;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real sockets on 127.0.0.1, several nodes in one JVM, short timeouts. A "game tick" thread calls markAlive
 * on every node like the client does each tick; without it a claim lapses claimExpiry after the node started,
 * which made the tests fail whenever a busy CI machine was slow (frozen() stops it for one node).
 */
class CoopNodeTest {
    private static final String SERVER = "play.example.net";
    private final List<CoopNode> nodes = new CopyOnWriteArrayList<>();
    // Below the Linux ephemeral range (32768+): a dial to a free port there can connect to itself and flake.
    private final int base = freeBase();

    /** A random block of 11 ports that are all free right now (a busy one made the port tests flaky). */
    private static int freeBase() {
        Random r = new Random();
        for (int attempt = 0; attempt < 200; attempt++) {
            int b = 20000 + r.nextInt(12000);
            boolean free = true;
            for (int p = b; p <= b + 10 && free; p++) {
                try (ServerSocket s = new ServerSocket()) {
                    s.setReuseAddress(false);
                    s.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), p));
                } catch (IOException e) {
                    free = false;
                }
            }
            if (free) return b;
        }
        throw new IllegalStateException("no free block of ports");
    }
    private final java.util.Set<CoopNode> frozen = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "test-game-tick");
        t.setDaemon(true);
        return t;
    });

    {
        ticker.scheduleWithFixedDelay(() -> {
            for (CoopNode n : nodes) if (!frozen.contains(n)) n.markAlive();
        }, 0, 50, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    @AfterEach
    void closeAll() {
        ticker.shutdownNow();
        nodes.forEach(CoopNode::close);
    }

    /** heartbeat 100 ms, member timeout 3 s, claim expiry 2.5 s, scan 100 ms, claim wait 3 s. */
    private NodeConfig cfg(String name) {
        return new NodeConfig(name, "uuid-" + name, base, 10, 100, 3000, 2500, 100, 3000);
    }

    private CoopNode node(String name) throws Exception {
        return node(name, SERVER);
    }

    private CoopNode node(String name, String server) throws Exception {
        CoopNode n = new CoopNode(cfg(name));
        n.start();
        n.markAlive();
        nodes.add(n);
        n.setServer(server);
        Thread.sleep(5);   // distinct join times so the leader is deterministic
        return n;
    }

    /** The node's internal lock: holding it keeps that node's network threads from handling a message. */
    private static Object nodeLock(CoopNode n) throws ReflectiveOperationException {
        var f = CoopNode.class.getDeclaredField("lock");
        f.setAccessible(true);
        return f.get(n);
    }

    private static void waitFor(String what, BooleanSupplier cond) throws InterruptedException {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(20);
        }
        fail("timed out waiting for " + what);
    }

    /** Every node is on the run before anyone claims: a claim carries the claimer's run id. */
    private void waitForRun(String run) throws InterruptedException {
        waitFor("run " + run, () -> nodes.stream().filter(CoopNode::isRunning).allMatch(n -> run.equals(n.runId())));
    }

    private void waitForGroup(int size) throws InterruptedException {
        waitFor("group of " + size, () -> nodes.stream().filter(CoopNode::isRunning)
                .allMatch(n -> n.members().size() == size));
    }

    @Test
    void tenInstancesFindEachOtherAndAgreeOnLeader() throws Exception {
        for (int i = 0; i < 10; i++) node("Alt" + i);
        waitForGroup(10);
        for (CoopNode n : nodes) {
            assertEquals("Alt0", n.leaderName());
            assertEquals(nodes.get(0).members(), n.members(), "same order everywhere");
        }
        assertTrue(nodes.get(0).isLeader());
        assertFalse(nodes.get(5).isLeader());

        CoopNode eleventh = new CoopNode(cfg("Alt10"));
        IOException e = assertThrows(IOException.class, eleventh::start);
        assertTrue(e.getMessage().contains("busy"));
    }

    @Test
    void onlyOneOfManyGetsTheSameAction() throws Exception {
        for (int i = 0; i < 6; i++) node("P" + i);
        waitForGroup(6);
        nodes.get(0).beginRun("run1");
        waitForRun("run1");

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            for (int action = 0; action < 30; action++) {
                final int a = action;
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Boolean>> res = new ArrayList<>();
                for (CoopNode n : nodes) res.add(pool.submit(() -> { go.await(); return n.claim(0, a); }));
                go.countDown();
                int winners = 0;
                for (Future<Boolean> f : res) if (f.get()) winners++;
                assertEquals(1, winners, "action " + a);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void doneAndClaimsAreVisibleToAll() throws Exception {
        CoopNode a = node("A"), b = node("B"), c = node("C");
        waitForGroup(3);
        a.beginRun("r");
        waitForRun("r");

        assertTrue(b.claim(2, 7));
        waitFor("claim mirrored", () -> c.handledByOther(2, 7) && a.handledByOther(2, 7));
        assertFalse(b.handledByOther(2, 7));
        assertFalse(c.claim(2, 7));

        b.markDone(2, 7);
        waitFor("done mirrored", () -> a.isDone(2, 7) && c.isDone(2, 7));
        assertFalse(b.claim(2, 7));

        assertTrue(c.claim(0, 1));
        c.release(0, 1);
        waitFor("release mirrored", () -> !a.handledByOther(0, 1));
        assertTrue(b.claim(0, 1));
    }

    /** The game polls claims without blocking: the answer and "this one is mine" must be there when it looks. */
    @Test
    void asyncClaimAnswerIsSeenAsHeldBySelf() throws Exception {
        CoopNode a = node("A"), b = node("B");
        waitForGroup(2);
        a.beginRun("r");
        waitForRun("r");

        var f = b.claimAsync(3, 4);
        assertTrue(f.get(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(b.heldBySelf(3, 4), "granted claim is ours as soon as the answer is in");
        assertFalse(b.handledByOther(3, 4));
        waitFor("leader sees B's claim", () -> a.handledByOther(3, 4));
        assertFalse(a.heldBySelf(3, 4));

        assertTrue(a.claimAsync(5, 5).getNow(false), "the leader decides its own claims at once");
        assertTrue(a.heldBySelf(5, 5));

        b.markDone(3, 4);
        assertFalse(b.heldBySelf(3, 4), "done is no longer a held claim");
        waitFor("done mirrored", () -> a.isDone(3, 4));

        // a "yes" that comes back after the member stopped waiting is handed back at once. The leader is held
        // (its lock) until B has given up: otherwise a fast answer could beat complete(false) and the claim would
        // rightly stay B's, which made this test flaky on slow CI machines.
        java.util.concurrent.CompletableFuture<Boolean> late;
        synchronized (nodeLock(a)) {
            late = b.claimAsync(6, 6);
            assertTrue(late.complete(false), "B gave up before the leader could answer");
        }
        waitFor("late yes released", () -> !a.handledByOther(6, 6) && !b.heldBySelf(6, 6));
        assertTrue(a.claim(6, 6), "nobody is stuck on the abandoned claim");

        // the other order: the "yes" is already in when the member gives up, so the claim stays the member's
        var early = b.claimAsync(7, 7);
        waitFor("early answer", early::isDone);
        assertFalse(early.complete(false));
        assertTrue(early.getNow(false));
        assertTrue(b.heldBySelf(7, 7), "an answered claim is not dropped by a late give-up");
        assertFalse(a.claim(7, 7));
    }

    @Test
    void locksWorkLikeClaims() throws Exception {
        CoopNode a = node("A"), b = node("B");
        waitForGroup(2);
        assertTrue(b.tryLock("chest:1,64,-3"));
        waitFor("lock seen", () -> "B".equals(a.lockHolder("chest:1,64,-3")));
        assertFalse(a.tryLock("chest:1,64,-3"));
        a.beginRun("new run");
        assertEquals("B", a.lockHolder("chest:1,64,-3"), "locks survive a new run");
        b.unlock("chest:1,64,-3");
        waitFor("unlocked", () -> a.lockHolder("chest:1,64,-3") == null);
        assertTrue(a.tryLock("chest:1,64,-3"));
    }

    @Test
    void crashedMemberLosesClaimsAndLeaderFailsOver() throws Exception {
        CoopNode a = node("A"), b = node("B"), c = node("C");
        waitForGroup(3);
        a.beginRun("r");
        waitForRun("r");
        assertTrue(b.claim(0, 0));
        assertTrue(b.tryLock("chest"));
        assertTrue(c.claim(0, 1));
        waitFor("mirrored", () -> c.handledByOther(0, 0) && b.handledByOther(0, 1));

        List<String> left = new CopyOnWriteArrayList<>();
        c.addListener(new CoopListener() {
            @Override public void memberLeft(String p) { left.add(p); }
        });
        b.close();
        waitFor("B gone", () -> c.members().equals(List.of("A", "C")));
        waitFor("memberLeft fired", () -> left.equals(List.of("B")));
        assertFalse(c.handledByOther(0, 0), "B's claim released");
        assertNull(c.lockHolder("chest"));

        List<String> leaders = new CopyOnWriteArrayList<>();
        c.addListener(new CoopListener() {
            @Override public void leaderChanged(String l) { leaders.add(l); }
        });
        a.close();
        waitFor("C leads", () -> c.isLeader() && c.members().equals(List.of("C")));
        waitFor("leaderChanged fired", () -> leaders.equals(List.of("C")));
        assertFalse(c.handledByOther(0, 1));
        assertTrue(c.claim(0, 1), "own claim survives failover");
        assertTrue(c.claim(0, 0), "now free");
    }

    @Test
    void silentMemberTimesOut() throws Exception {
        CoopNode a = node("A");
        // a fake instance that says hello and then goes silent (frozen process)
        Socket s = new Socket(InetAddress.getLoopbackAddress(), a.port());
        DataOutputStream out = new DataOutputStream(s.getOutputStream());
        JsonObject b = new JsonObject();
        b.addProperty("magic", CoopMessages.MAGIC);
        b.addProperty("proto", CoopMessages.PROTOCOL);
        b.addProperty("node", "fake-node");
        b.addProperty("player", "Frozen");
        b.addProperty("uuid", "");
        b.addProperty("port", base + 9);
        b.addProperty("started", 0L);
        b.addProperty("since", 0L);
        b.addProperty("server", SERVER);
        JsonObject env = new JsonObject();
        env.addProperty("t", CoopMessages.HELLO);
        env.addProperty("from", "Frozen");
        env.add("b", b);
        Frames.write(out, Frames.encode(env.toString()));
        out.flush();
        waitFor("fake joined", () -> a.members().equals(List.of("Frozen", "A")));
        assertEquals("Frozen", a.leaderName());
        waitFor("fake dropped", () -> a.members().equals(List.of("A")));
        assertTrue(a.isLeader());
        s.close();
    }

    @Test
    void frozenGameLosesClaimsButStaysMember() throws Exception {
        CoopNode a = node("A"), b = node("B");
        waitForGroup(2);
        assertTrue(b.claim(0, 0));
        waitFor("seen", () -> a.handledByOther(0, 0));
        // B's network threads keep heartbeating, but its game stops ticking: after claimExpiry (2.5 s) the claim lapses
        frozen.add(b);
        waitFor("claim expired", () -> !a.handledByOther(0, 0));
        assertEquals(List.of("A", "B"), a.members());
        assertTrue(a.claim(0, 0));
    }

    @Test
    void differentServersAreSeparateGroups() throws Exception {
        CoopNode a = node("A", "server-one"), b = node("B", "server-two"), c = node("C", "server-one");
        waitFor("groups", () -> a.members().equals(List.of("A", "C")) && b.members().equals(List.of("B")));
        assertTrue(b.isLeader());

        b.setServer("server-one");
        waitFor("B joined as newest", () -> a.members().equals(List.of("A", "C", "B")) && b.members().size() == 3);
        assertEquals("A", b.leaderName());

        a.setServer("");
        assertFalse(a.isActive());
        assertTrue(a.members().isEmpty());
        waitFor("C leads", () -> b.members().equals(List.of("C", "B")));
    }

    @Test
    void appMessagesReachMembers() throws Exception {
        CoopNode a = node("A"), b = node("B"), c = node("C");
        waitForGroup(3);
        List<String> got = Collections.synchronizedList(new ArrayList<>());
        for (CoopNode n : List.of(b, c)) {
            n.on(CoopMessages.PLAN, (from, body) -> got.add(n.selfName() + "<-" + from + ":" + body.get("v").getAsInt()));
        }
        JsonObject body = new JsonObject();
        body.addProperty("v", 3);
        assertEquals(2, a.broadcast(CoopMessages.PLAN, body));
        waitFor("broadcast", () -> got.size() == 2);
        assertTrue(got.containsAll(List.of("B<-A:3", "C<-A:3")));

        AtomicInteger direct = new AtomicInteger();
        a.on(CoopMessages.MATERIAL_STATUS, (from, bd) -> { if (from.equals("C")) direct.incrementAndGet(); });
        assertTrue(c.send("A", CoopMessages.MATERIAL_STATUS, new JsonObject()));
        assertFalse(c.send("Nobody", CoopMessages.MATERIAL_STATUS, new JsonObject()));
        waitFor("direct", () -> direct.get() == 1);

        assertThrows(IllegalArgumentException.class, () -> a.broadcast("net.claim", new JsonObject()));
    }

    @Test
    void positionsTravelInHeartbeats() throws Exception {
        CoopNode a = node("A"), b = node("B");
        waitForGroup(2);
        b.setPosition(10, 64, -20, "minecraft:overworld");
        waitFor("pos", () -> a.position("B") != null);
        assertArrayEquals(new int[]{10, 64, -20}, a.position("B"));
        assertEquals("minecraft:overworld", a.dimension("B"));
        assertEquals("uuid-B", a.uuid("B"));
        assertNull(a.position("Nobody"));
    }

    @Test
    void sameAccountTwiceIsIgnored() throws Exception {
        CoopNode a = node("Same");
        CoopNode b = node("Same");
        CoopNode c = node("Other");
        waitFor("pairs", () -> c.members().size() == 2);
        Thread.sleep(300);
        assertEquals(2, c.members().size());
        assertTrue(a.members().size() <= 2 && b.members().size() <= 2);
    }

    @Test
    void foreignProgramOnAPortIsSkipped() throws Exception {
        try (ServerSocket squatter = new ServerSocket(base + 1, 5, InetAddress.getLoopbackAddress())) {
            CoopNode a = node("A");   // gets base
            CoopNode b = node("B");   // base+1 busy -> base+2
            assertEquals(base + 2, b.port());
            waitForGroup(2);
        }
    }

    @Test
    void lateJoinerGetsTheClaimTable() throws Exception {
        CoopNode a = node("A"), b = node("B");
        waitForGroup(2);
        a.beginRun("r");
        waitForRun("r");
        assertTrue(b.claim(0, 0));
        a.markDone(0, 1);
        CoopNode c = node("C");
        waitForGroup(3);
        waitFor("synced", () -> "r".equals(c.runId()) && c.isDone(0, 1) && c.handledByOther(0, 0));
    }
}
