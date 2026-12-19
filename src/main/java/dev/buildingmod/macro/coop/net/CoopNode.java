package dev.buildingmod.macro.coop.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * One co-op instance. Up to 10 nodes (one per game instance on this PC, each on its own account) find each
 * other on 127.0.0.1 ports {@code portBase..portBase+9}, form a full mesh, and group by server: only nodes
 * that report the same server key are members of one group. Never talks to any non-loopback address.
 *
 * <p>Leader = the member that has been in the group longest, i.e. the first instance started on this server
 * (ties: node id). An instance that reconnects to the server rejoins as the newest member. It decides claims; every member mirrors
 * the claim table from the leader's broadcasts, so after a leader crash the next-oldest member takes over
 * with the same state.
 *
 * <p>Threads: public methods are safe from any thread. Message handlers and listeners run on network
 * threads. {@link #claim} and {@link #tryLock} block (up to {@code claimWaitMs}) and must not be called from
 * a handler or listener.
 */
public final class CoopNode implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/coop");
    private static final long BUSY_PORT_BACKOFF_MS = 10_000;
    private static final long RESYNC_MS = 1_000;

    private final NodeConfig cfg;
    private final LongSupplier clock;
    private final String nodeId = UUID.randomUUID().toString();
    private final long startedAt;
    /** When this node joined its current server group (= its "start" for leader election). */
    private volatile long groupSince;
    private final Object lock = new Object();

    private final List<Peer> peers = new ArrayList<>();               // every open connection
    private final Map<Integer, Long> portBackoff = new HashMap<>();
    private final ClaimTable table = new ClaimTable();
    private final Map<Long, Pending> pending = new HashMap<>();
    private long nextRequest = 1;

    private final Map<String, List<MessageHandler>> handlers = new ConcurrentHashMap<>();
    private final List<CoopListener> listeners = new CopyOnWriteArrayList<>();

    private ServerSocket listener;
    private int port = -1;
    private ScheduledExecutorService scheduler;
    private volatile boolean running;

    private volatile String serverKey = "";
    private volatile long lastTick;
    private volatile int[] position;
    private volatile String dimension;

    /** Last published group view, used to diff membership and fire events. */
    private List<String> lastMembers = List.of();
    private String lastLeader;

    private record Pending(CompletableFuture<Boolean> future, String leaderNodeId, String key) {}

    public CoopNode(NodeConfig cfg) {
        this(cfg, System::currentTimeMillis);
    }

    CoopNode(NodeConfig cfg, LongSupplier clock) {
        this.cfg = Objects.requireNonNull(cfg);
        this.clock = clock;
        this.startedAt = clock.getAsLong();
        this.lastTick = startedAt;
    }

    // ------------------------------------------------------------------ lifecycle

    /** Binds the first free co-op port and starts looking for the others. Throws if all ports are busy. */
    public void start() throws IOException {
        synchronized (lock) {
            if (running) return;
            InetAddress lo = InetAddress.getLoopbackAddress();
            IOException last = null;
            for (int p = cfg.portBase(); p < cfg.portBase() + cfg.portCount(); p++) {
                ServerSocket s = new ServerSocket();
                try {
                    s.setReuseAddress(false);      // Windows: never share a port with another instance
                    s.bind(new InetSocketAddress(lo, p), 16);
                    listener = s;
                    port = p;
                    break;
                } catch (IOException e) {
                    last = e;
                    try { s.close(); } catch (IOException ignored) {}
                }
            }
            if (listener == null) {
                throw new IOException("all " + cfg.portCount() + " co-op ports from " + cfg.portBase()
                        + " are busy (max " + cfg.portCount() + " instances)", last);
            }
            running = true;
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "coop-timer-" + cfg.player());
                t.setDaemon(true);
                return t;
            });
        }
        Thread acceptor = new Thread(this::acceptLoop, "coop-accept-" + cfg.player());
        acceptor.setDaemon(true);
        acceptor.start();
        long tick = Math.max(50, Math.min(cfg.heartbeatMs(), cfg.scanMs()));
        scheduler.scheduleWithFixedDelay(this::safeScan, 0, cfg.scanMs(), TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::safeHeartbeat, cfg.heartbeatMs(), cfg.heartbeatMs(), TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::safeSweep, tick, tick, TimeUnit.MILLISECONDS);
        LOG.info("Co-op node {} listening on 127.0.0.1:{}", cfg.player(), port);
    }

    /** Says goodbye (members release this node's claims at once) and closes everything. */
    @Override
    public void close() {
        List<Peer> toClose;
        synchronized (lock) {
            if (!running) return;
            running = false;
            toClose = new ArrayList<>(peers);
            byte[] bye = frame(CoopMessages.BYE, new JsonObject());
            for (Peer p : toClose) {
                if (p.ready) p.send(bye);
                p.closeAfterFlush();
            }
            peers.clear();
            failPending(null);
            try { listener.close(); } catch (IOException ignored) {}
            scheduler.shutdownNow();
        }
        fire(diffGroup());
    }

    public boolean isRunning() {
        return running;
    }

    /** Port this node listens on, or -1. */
    public int port() {
        return port;
    }

    // ------------------------------------------------------------------ local state from the game

    /** Current server ("" = not in a world). Only nodes on the same server form a group. */
    public void setServer(String key) {
        String k = key == null ? "" : key;
        if (k.equals(serverKey)) return;
        groupSince = clock.getAsLong();
        serverKey = k;
        broadcastHeartbeat();
        fire(diffGroup());
    }

    public String server() {
        return serverKey;
    }

    /** Call every client tick: a game that stops ticking (frozen) loses its claims after claimExpiryMs. */
    public void markAlive() {
        lastTick = clock.getAsLong();
    }

    /** This player's block position and dimension id, shared with the group in the heartbeat. */
    public void setPosition(int x, int y, int z, String dim) {
        position = new int[]{x, y, z};
        dimension = dim;
    }

    // ------------------------------------------------------------------ group view

    /** In a group context: running and on a server. A lone instance is active (group of one). */
    public boolean isActive() {
        return running && !serverKey.isEmpty();
    }

    public String selfName() {
        return cfg.player();
    }

    /** Player names of the group, leader first, then by start order. Empty when not active. */
    public List<String> members() {
        synchronized (lock) {
            return groupLocked().stream().map(m -> m.name).toList();
        }
    }

    public boolean isLeader() {
        String l = leaderName();
        return l != null && l.equals(cfg.player());
    }

    public String leaderName() {
        synchronized (lock) {
            List<Member> g = groupLocked();
            return g.isEmpty() ? null : g.get(0).name;
        }
    }

    /** {x,y,z} of a member (from its last heartbeat), or null if unknown. */
    public int[] position(String player) {
        if (cfg.player().equals(player)) return copy(position);
        Peer p = memberPeer(player);
        return p == null ? null : copy(p.position);
    }

    /** Dimension id of a member, e.g. "minecraft:overworld", or null if unknown. */
    public String dimension(String player) {
        if (cfg.player().equals(player)) return dimension;
        Peer p = memberPeer(player);
        return p == null ? null : p.dimension;
    }

    /** Account UUID a member announced, or null. */
    public String uuid(String player) {
        if (cfg.player().equals(player)) return cfg.uuid();
        Peer p = memberPeer(player);
        return p == null ? null : p.uuid;
    }

    public void addListener(CoopListener l) {
        listeners.add(l);
    }

    public void removeListener(CoopListener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------ application messages

    /** Registers a handler for an application message type (not "net.*"). */
    public void on(String type, MessageHandler h) {
        requireAppType(type);
        handlers.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(h);
    }

    /** Sends to every other group member. Returns how many it was queued for. */
    public int broadcast(String type, JsonObject body) {
        requireAppType(type);
        return broadcastRaw(type, body);
    }

    /** Sends to one member; false if that player is not in the group. */
    public boolean send(String player, String type, JsonObject body) {
        requireAppType(type);
        Peer p = memberPeer(player);
        return p != null && p.send(frame(type, body));
    }

    // ------------------------------------------------------------------ claims

    /** Starts (or joins) a run: action claims and done marks are per run. The leader also tells everyone. */
    public void beginRun(String runId) {
        synchronized (lock) {
            table.beginRun(runId);
            if (isLeaderLocked()) {
                JsonObject b = new JsonObject();
                b.addProperty("run", table.runId());
                broadcastRaw(CoopMessages.RUN, b);
            }
        }
    }

    public String runId() {
        synchronized (lock) {
            return table.runId();
        }
    }

    /** True if THIS instance may do action (segment, index) now; claims it. Blocks up to claimWaitMs. */
    public boolean claim(int segment, int index) {
        return await(claimAsync(segment, index));
    }

    public CompletableFuture<Boolean> claimAsync(int segment, int index) {
        return request(ClaimTable.actionKey(segment, index));
    }

    /** Marks an action done for the whole group (no leader round-trip; done is final). */
    public void markDone(int segment, int index) {
        String key = ClaimTable.actionKey(segment, index);
        synchronized (lock) {
            if (!isActive()) return;
            table.markDone(key, cfg.player());
            broadcastEvent(key, cfg.player(), "done");
        }
    }

    /** Gives up our claim on an action (e.g. could not reach it) so someone else can take it. */
    public void release(int segment, int index) {
        releaseKey(ClaimTable.actionKey(segment, index));
    }

    /** True if another member already did this action or holds a live claim on it. */
    public boolean handledByOther(int segment, int index) {
        synchronized (lock) {
            return table.handledByOther(ClaimTable.actionKey(segment, index), cfg.player(), this::aliveLocked);
        }
    }

    /** True if THIS instance holds a live claim on the action (granted, not done yet). */
    public boolean heldBySelf(int segment, int index) {
        synchronized (lock) {
            return cfg.player().equals(table.holder(ClaimTable.actionKey(segment, index), this::aliveLocked));
        }
    }

    public boolean isDone(int segment, int index) {
        synchronized (lock) {
            return table.isDone(ClaimTable.actionKey(segment, index));
        }
    }

    /** Generic group-wide lock (e.g. "chest:x,y,z"). Same expiry/drop rules as claims; survives new runs. */
    public boolean tryLock(String key) {
        return await(tryLockAsync(key));
    }

    public CompletableFuture<Boolean> tryLockAsync(String key) {
        return request(ClaimTable.lockKey(key));
    }

    public void unlock(String key) {
        releaseKey(ClaimTable.lockKey(key));
    }

    /** Player holding a live lock on key, or null. */
    public String lockHolder(String key) {
        synchronized (lock) {
            return table.holder(ClaimTable.lockKey(key), this::aliveLocked);
        }
    }

    // ------------------------------------------------------------------ internals: claims

    private CompletableFuture<Boolean> request(String key) {
        synchronized (lock) {
            if (!isActive()) return CompletableFuture.completedFuture(false);
            List<Member> g = groupLocked();
            Member leader = g.get(0);
            if (leader.peer == null) {
                return CompletableFuture.completedFuture(decideLocked(key, cfg.player(), table.runId()));
            }
            // done is final, so a local "no" is safe; a claim seen locally may already be released at the leader
            if (table.isDone(key)) return CompletableFuture.completedFuture(false);
            long id = nextRequest++;
            CompletableFuture<Boolean> f = new CompletableFuture<>();
            pending.put(id, new Pending(f, leader.peer.nodeId, key));
            JsonObject b = new JsonObject();
            b.addProperty("req", id);
            b.addProperty("key", key);
            b.addProperty("run", table.runId());
            if (!leader.peer.send(frame(CoopMessages.CLAIM, b))) {
                pending.remove(id);
                f.complete(false);
            }
            return f;
        }
    }

    private boolean await(CompletableFuture<Boolean> f) {
        try {
            return f.get(cfg.claimWaitMs(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // timeout: safe answer is "not yours"
        }
        // A "yes" can land between the timeout and here. complete(false) then does nothing and the claim stays
        // ours in the table (nothing hands it back), so answering "no" would strand it: nobody would ever do it.
        f.complete(false);
        try {
            return f.getNow(false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Leader only. */
    private boolean decideLocked(String key, String who, String run) {
        if (ClaimTable.isAction(key) && !Objects.equals(run, table.runId())) return false;
        boolean ok = table.tryClaim(key, who, this::aliveLocked);
        if (ok) broadcastEvent(key, who, "claimed");
        return ok;
    }

    private void releaseKey(String key) {
        synchronized (lock) {
            if (table.release(key, cfg.player())) broadcastEvent(key, cfg.player(), "released");
        }
    }

    private void broadcastEvent(String key, String holder, String state) {
        JsonObject b = new JsonObject();
        b.addProperty("key", key);
        b.addProperty("holder", holder);
        b.addProperty("state", state);
        b.addProperty("run", table.runId());
        broadcastRaw(CoopMessages.CLAIM_EVENT, b);
    }

    /** A holder is alive while it heartbeats and its game ticks; members that left are never alive. */
    private boolean aliveLocked(String player) {
        if (cfg.player().equals(player)) return true;
        long now = clock.getAsLong();
        for (Peer p : peers) {
            if (!p.ready || !player.equals(p.player) || !serverKey.equals(p.server)) continue;
            long heard = now - p.lastHeard;
            long lastTickAgo = heard + p.tickAgeMs;
            return heard <= cfg.claimExpiryMs() && lastTickAgo <= cfg.claimExpiryMs();
        }
        return false;
    }

    private void failPending(String leaderNodeId) {
        pending.values().removeIf(p -> {
            if (leaderNodeId != null && !leaderNodeId.equals(p.leaderNodeId)) return false;
            p.future.complete(false);
            return true;
        });
    }

    // ------------------------------------------------------------------ internals: group

    private record Member(String name, long startedAt, String nodeId, Peer peer) {}

    private List<Member> groupLocked() {
        if (!isActive()) return List.of();
        List<Member> g = new ArrayList<>();
        g.add(new Member(cfg.player(), groupSince, nodeId, null));
        for (Peer p : peers) {
            if (p.ready && serverKey.equals(p.server)) g.add(new Member(p.player, p.startedAt, p.nodeId, p));
        }
        g.sort(Comparator.comparingLong(Member::startedAt).thenComparing(Member::nodeId));
        return g;
    }

    private boolean isLeaderLocked() {
        List<Member> g = groupLocked();
        return !g.isEmpty() && g.get(0).peer == null;
    }

    private Peer memberPeer(String player) {
        synchronized (lock) {
            if (!isActive()) return null;
            for (Peer p : peers) {
                if (p.ready && p.player.equals(player) && serverKey.equals(p.server)) return p;
            }
            return null;
        }
    }

    /** Recomputes the group, releases claims of members that left, returns listener events to fire. */
    private List<Runnable> diffGroup() {
        List<Runnable> events = new ArrayList<>();
        synchronized (lock) {
            List<Member> g = groupLocked();
            List<String> now = g.stream().map(Member::name).toList();
            String leader = g.isEmpty() ? null : g.get(0).name;
            for (String old : lastMembers) {
                if (!now.contains(old)) {
                    int n = table.releaseAll(old);
                    if (n > 0) LOG.info("Co-op: released {} claim(s) of {}", n, old);
                    events.add(() -> listeners.forEach(l -> l.memberLeft(old)));
                }
            }
            for (String m : now) {
                if (!lastMembers.contains(m)) events.add(() -> listeners.forEach(l -> l.memberJoined(m)));
            }
            boolean leaderChanged = !Objects.equals(leader, lastLeader);
            if (leaderChanged) {
                events.add(() -> listeners.forEach(l -> l.leaderChanged(leader)));
                if (leader != null) LOG.info("Co-op leader: {} ({} member(s))", leader, now.size());
            }
            // a new leader (or a leader that just got new members) shares its claim table
            if (!g.isEmpty() && g.get(0).peer == null) {
                for (Member m : g) {
                    if (m.peer != null && (leaderChanged || !lastMembers.contains(m.name))) sendSync(m.peer);
                }
            }
            lastMembers = now;
            lastLeader = leader;
        }
        return events;
    }

    private void fire(List<Runnable> events) {
        for (Runnable r : events) {
            try {
                r.run();
            } catch (RuntimeException e) {
                LOG.warn("Co-op listener failed", e);
            }
        }
    }

    private void sendSync(Peer p) {
        JsonObject b = new JsonObject();
        b.addProperty("run", table.runId());
        JsonArray arr = new JsonArray();
        for (ClaimTable.Entry e : table.snapshot()) {
            JsonObject o = new JsonObject();
            o.addProperty("key", e.key());
            o.addProperty("holder", e.holder());
            o.addProperty("state", e.state().name());
            arr.add(o);
        }
        b.add("entries", arr);
        p.send(frame(CoopMessages.SYNC, b));
    }

    // ------------------------------------------------------------------ internals: wire

    private byte[] frame(String type, JsonObject body) {
        JsonObject env = new JsonObject();
        env.addProperty("t", type);
        env.addProperty("from", cfg.player());
        env.add("b", body == null ? new JsonObject() : body);
        return Frames.encode(env.toString());
    }

    private int broadcastRaw(String type, JsonObject body) {
        byte[] f = frame(type, body);
        int n = 0;
        synchronized (lock) {
            if (!isActive()) return 0;
            for (Peer p : peers) {
                if (p.ready && serverKey.equals(p.server) && p.send(f)) n++;
            }
        }
        return n;
    }

    private JsonObject helloBody() {
        JsonObject b = new JsonObject();
        b.addProperty("magic", CoopMessages.MAGIC);
        b.addProperty("proto", CoopMessages.PROTOCOL);
        b.addProperty("node", nodeId);
        b.addProperty("player", cfg.player());
        b.addProperty("uuid", cfg.uuid());
        b.addProperty("port", port);
        b.addProperty("started", startedAt);
        b.addProperty("since", groupSince);
        b.addProperty("server", serverKey);
        return b;
    }

    private JsonObject heartbeatBody() {
        JsonObject b = new JsonObject();
        b.addProperty("server", serverKey);
        b.addProperty("since", groupSince);
        b.addProperty("tickAge", Math.max(0, clock.getAsLong() - lastTick));
        int[] pos = position;
        if (pos != null) {
            JsonArray a = new JsonArray();
            for (int v : pos) a.add(v);
            b.add("pos", a);
        }
        if (dimension != null) b.addProperty("dim", dimension);
        synchronized (lock) {
            b.addProperty("run", table.runId());   // lets the leader notice a member that missed its sync
        }
        return b;
    }

    private void broadcastHeartbeat() {
        byte[] f = frame(CoopMessages.HEARTBEAT, heartbeatBody());
        synchronized (lock) {
            for (Peer p : peers) if (p.ready) p.send(f);   // to every ready peer: they need our server key
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket s = listener.accept();
                if (!s.getInetAddress().isLoopbackAddress()) {
                    s.close();
                    continue;
                }
                attach(s, -1);
            } catch (SocketException e) {
                if (!running) return;
            } catch (IOException e) {
                if (!running) return;
                LOG.debug("Co-op accept failed", e);
            }
        }
    }

    private void attach(Socket s, int dialledPort) throws IOException {
        s.setTcpNoDelay(true);
        Peer p = new Peer(s, dialledPort, clock.getAsLong());
        synchronized (lock) {
            if (!running) {
                s.close();
                return;
            }
            peers.add(p);
        }
        p.start(cfg.player(), this::onFrame, this::onClosed);
        p.send(frame(CoopMessages.HELLO, helloBody()));
    }

    /** Dials every higher port that has no connection yet (the lower port always dials, so no duplicates). */
    private void scan() {
        long now = clock.getAsLong();
        List<Integer> targets = new ArrayList<>();
        synchronized (lock) {
            if (!running) return;
            for (int p = port + 1; p < cfg.portBase() + cfg.portCount(); p++) {
                final int q = p;
                if (peers.stream().anyMatch(x -> x.port == q)) continue;
                Long until = portBackoff.get(p);
                if (until != null && until > now) continue;
                targets.add(p);
            }
        }
        for (int p : targets) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), p), 200);
                attach(s, p);
            } catch (IOException e) {
                try { s.close(); } catch (IOException ignored) {}
                // nothing listening: normal, try again next scan
            }
        }
    }

    /** Drops silent peers and peers that never said hello. */
    private void sweep() {
        long now = clock.getAsLong();
        List<Peer> dead = new ArrayList<>();
        synchronized (lock) {
            for (Peer p : peers) {
                if (now - p.lastHeard > cfg.memberTimeoutMs()) dead.add(p);
            }
        }
        for (Peer p : dead) {
            LOG.info("Co-op: {} timed out", p.player == null ? "unknown peer" : p.player);
            p.close();
            onClosed(p);
        }
    }

    private void onClosed(Peer p) {
        synchronized (lock) {
            if (!peers.remove(p)) return;
            if (p.nodeId != null) failPending(p.nodeId);
            // a dialled port that never said a valid hello is probably another program: leave it alone a while
            if (!p.ready && p.port >= 0) portBackoff.put(p.port, clock.getAsLong() + BUSY_PORT_BACKOFF_MS);
        }
        fire(diffGroup());
    }

    private void onFrame(Peer p, String text) {
        JsonObject env = JsonParser.parseString(text).getAsJsonObject();
        String type = env.get("t").getAsString();
        JsonObject b = env.has("b") && env.get("b").isJsonObject() ? env.getAsJsonObject("b") : new JsonObject();
        p.lastHeard = clock.getAsLong();

        if (!p.ready) {
            if (!CoopMessages.HELLO.equals(type)) return;
            onHello(p, b);
            return;
        }
        switch (type) {
            case CoopMessages.HELLO -> { }
            case CoopMessages.HEARTBEAT -> onHeartbeat(p, b);
            case CoopMessages.BYE -> { p.close(); onClosed(p); }
            case CoopMessages.CLAIM -> onClaim(p, b);
            case CoopMessages.CLAIM_RES -> onClaimRes(b);
            case CoopMessages.CLAIM_EVENT -> onClaimEvent(p, b);
            case CoopMessages.RUN -> onRun(p, b);
            case CoopMessages.SYNC -> onSync(p, b);
            default -> {
                if (CoopMessages.isTransport(type)) return;   // newer transport message: ignore
                if (!isActive() || !serverKey.equals(p.server)) return;
                List<MessageHandler> hs = handlers.get(type);
                if (hs == null) return;
                for (MessageHandler h : hs) {
                    try {
                        h.handle(p.player, b);
                    } catch (RuntimeException e) {
                        LOG.warn("Co-op handler for {} failed", type, e);
                    }
                }
            }
        }
    }

    private void onHello(Peer p, JsonObject b) {
        if (!CoopMessages.MAGIC.equals(str(b, "magic")) || b.get("proto") == null
                || b.get("proto").getAsInt() != CoopMessages.PROTOCOL) {
            LOG.warn("Co-op: refused a peer with another protocol");
            closePeer(p);
            return;
        }
        String node = str(b, "node");
        String player = str(b, "player");
        boolean refuse;
        synchronized (lock) {
            refuse = node == null || player == null || node.equals(nodeId) || player.equals(cfg.player())
                    || peers.stream().anyMatch(x -> x != p && x.ready && (node.equals(x.nodeId) || player.equals(x.player)));
            if (!refuse) {
                p.nodeId = node;
                p.player = player;
                p.uuid = str(b, "uuid") == null ? "" : str(b, "uuid");
                p.startedAt = b.get("since").getAsLong();
                p.port = b.get("port").getAsInt();
                p.server = str(b, "server") == null ? "" : str(b, "server");
                p.ready = true;
            }
        }
        if (refuse) {
            if (player != null && player.equals(cfg.player())) {
                LOG.warn("Co-op: another instance is also logged in as {}; ignoring it", player);
            }
            closePeer(p);
            return;
        }
        p.send(frame(CoopMessages.HEARTBEAT, heartbeatBody()));
        fire(diffGroup());
    }

    private void onHeartbeat(Peer p, JsonObject b) {
        String server = str(b, "server") == null ? "" : str(b, "server");
        p.tickAgeMs = b.has("tickAge") ? b.get("tickAge").getAsLong() : 0;
        if (b.has("pos") && b.get("pos").isJsonArray()) {
            JsonArray a = b.getAsJsonArray("pos");
            if (a.size() == 3) p.position = new int[]{a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()};
        }
        p.dimension = str(b, "dim");
        long since = b.has("since") ? b.get("since").getAsLong() : p.startedAt;
        if (!server.equals(p.server) || since != p.startedAt) {
            synchronized (lock) {
                p.server = server;
                p.startedAt = since;
            }
            fire(diffGroup());
        }
        // A member on another run than ours missed the sync or the run message (they are only sent once, on
        // join / leader change / new run): send the table again, at most once a second per member.
        String run = str(b, "run");
        if (run != null) {
            synchronized (lock) {
                long now = clock.getAsLong();
                if (isActive() && isLeaderLocked() && serverKey.equals(p.server) && !run.equals(table.runId())
                        && now - p.lastSyncSent >= RESYNC_MS) {
                    p.lastSyncSent = now;
                    sendSync(p);
                }
            }
        }
    }

    private void onClaim(Peer p, JsonObject b) {
        long req = b.get("req").getAsLong();
        boolean ok;
        synchronized (lock) {
            ok = isLeaderLocked() && serverKey.equals(p.server)
                    && decideLocked(b.get("key").getAsString(), p.player, str(b, "run"));
        }
        JsonObject r = new JsonObject();
        r.addProperty("req", req);
        r.addProperty("ok", ok);
        p.send(frame(CoopMessages.CLAIM_RES, r));
    }

    private void onClaimRes(JsonObject b) {
        Pending pd;
        synchronized (lock) {
            pd = pending.remove(b.get("req").getAsLong());
        }
        if (pd == null) return;
        boolean ok = b.get("ok").getAsBoolean();
        // granted after we already gave up waiting: hand it back so nobody waits on a claim we don't use
        if (!pd.future.complete(ok) && ok) releaseKey(pd.key);
    }

    private void onClaimEvent(Peer p, JsonObject b) {
        String key = b.get("key").getAsString();
        String holder = b.get("holder").getAsString();
        String state = b.get("state").getAsString();
        synchronized (lock) {
            if (!serverKey.equals(p.server)) return;
            if (ClaimTable.isAction(key) && !Objects.equals(str(b, "run"), table.runId())) return;
            switch (state) {
                case "claimed" -> table.markClaimed(key, holder);
                case "done" -> table.markDone(key, holder);
                case "released" -> table.release(key, holder);
                default -> { }
            }
        }
    }

    private void onRun(Peer p, JsonObject b) {
        synchronized (lock) {
            List<Member> g = groupLocked();
            if (!g.isEmpty() && g.get(0).peer == p) table.beginRun(str(b, "run"));
        }
    }

    private void onSync(Peer p, JsonObject b) {
        synchronized (lock) {
            List<Member> g = groupLocked();
            if (g.isEmpty() || g.get(0).peer != p) return;   // only the leader's table counts
            List<ClaimTable.Entry> list = new ArrayList<>();
            for (JsonElement el : b.getAsJsonArray("entries")) {
                JsonObject o = el.getAsJsonObject();
                list.add(new ClaimTable.Entry(o.get("key").getAsString(), o.get("holder").getAsString(),
                        ClaimTable.State.valueOf(o.get("state").getAsString())));
            }
            // keep our own done marks the leader may not have seen yet
            for (ClaimTable.Entry e : table.snapshot()) {
                if (e.state() == ClaimTable.State.DONE && Objects.equals(str(b, "run"), table.runId())
                        && list.stream().noneMatch(x -> x.key().equals(e.key()))) list.add(e);
            }
            table.load(str(b, "run"), list);
        }
    }

    private void closePeer(Peer p) {
        p.close();
        onClosed(p);
    }

    private void safeScan() {
        try { scan(); } catch (RuntimeException e) { LOG.warn("Co-op scan failed", e); }
    }

    private void safeHeartbeat() {
        try { broadcastHeartbeat(); } catch (RuntimeException e) { LOG.warn("Co-op heartbeat failed", e); }
    }

    private void safeSweep() {
        try { sweep(); } catch (RuntimeException e) { LOG.warn("Co-op sweep failed", e); }
    }

    private static void requireAppType(String type) {
        if (type == null || type.isEmpty() || CoopMessages.isTransport(type)) {
            throw new IllegalArgumentException("not an application message type: " + type);
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static int[] copy(int[] a) {
        return a == null ? null : a.clone();
    }
}
