package dev.buildingmod.macro.coop.plan;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.Coop;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.coop.net.CoopListener;
import dev.buildingmod.macro.coop.net.CoopMessages;
import dev.buildingmod.macro.coop.net.CoopNode;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * {@link Coop} on top of the V8 transport. The leader partitions the shared block actions (see {@link Partitioner})
 * and broadcasts the plan; every member answers claim/handledByOther from it.
 *
 * Executor contract (per action, segment s, index i):
 * - handledByOther(s,i) true  -> skip it (done, claimed, or assigned to another live member).
 * - claim(s,i) true           -> do it, then markDone(s,i).
 * - both false                -> it is yours but not possible yet (a support someone else places is missing, or
 *                                another member is within 3 blocks): wait and ask again later.
 * Personal actions (MoveTo, commands, GUI clicks, UseItem, raw input) are never shared: claim is always true.
 * {@link #next()} gives this member's optimal order (supports first, sweeping away from neighbours).
 */
public final class CoopService implements Coop {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/coop-plan");
    public static final CoopService INSTANCE = new CoopService();

    private CoopNode node;
    private final Object lock = new Object();
    private MacroProgram program;
    /** "round" message: leader -> all, {runId: base run id, round}. */
    public static final String ROUND = "round";

    private String runId = "";
    private String baseRunId = "";
    private int round;
    private List<Job> jobs = List.of();
    private Map<String, Job> jobByKey = Map.of();
    private Map<Job, List<Job>> deps = Map.of();
    private Plan plan = Plan.empty();
    /** False after a program load or newRound until the leader's plan for this round is in. */
    private boolean planReady;
    private int version;
    private Map<String, Map<String, Integer>> needs = Map.of();
    /** Claims sent to the leader and not answered yet (claimNow), by claim key. Game thread only. */
    private final Map<String, ClaimPoll> inflight = new HashMap<>();

    /**
     * The leader re-partitions on this thread, never on the game thread: with a big build the split takes long
     * enough to freeze the leader's window for a moment whenever someone joined, left or a repetition started.
     */
    private static final java.util.concurrent.ExecutorService PLANNER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "coop-plan");
                t.setDaemon(true);
                return t;
            });

    private CoopService() {}

    // ------------------------------------------------------------ wiring

    /** Called every tick by CoopInit with the current node (null when co-op is off). */
    public void attach(CoopNode n) {
        if (n == node) return;
        node = n;
        if (n == null) return;
        n.on(CoopMessages.PROGRAM, (from, b) -> onProgram(b));
        n.on(CoopMessages.PLAN, (from, b) -> onPlan(b));
        n.on(CoopMessages.NEEDS, (from, b) -> onNeeds(b));
        n.on(CoopMessages.START, (from, b) -> onStart());
        n.on(CoopMessages.STOP, (from, b) -> onStop(from));
        n.on(ROUND, (from, b) -> onRound(b));
        n.addListener(new CoopListener() {
            @Override public void memberJoined(String p) { replanLater(); }
            @Override public void memberLeft(String p) { replanLater(); }
            @Override public void leaderChanged(String leader) { replanLater(); }
        });
    }

    private void replanLater() {
        replanAsync();
    }

    /** Leader: re-partition on the planner thread (in order); members ignore it. */
    void replanAsync() {
        PLANNER.execute(() -> {
            try {
                if (isLeader()) replanAndShare();
            } catch (RuntimeException e) {
                LOG.warn("Co-op re-plan failed", e);
            }
        });
    }

    // ------------------------------------------------------------ Coop

    @Override public boolean isActive() { CoopNode n = node; return n != null && n.isActive(); }

    @Override public List<String> members() {
        CoopNode n = node;
        return n == null ? List.of() : n.members();
    }

    @Override public boolean isLeader() { CoopNode n = node; return n != null && n.isActive() && n.isLeader(); }

    @Override
    public void startShared(MacroProgram p) {
        if (!isLeader()) return;
        String id = node.selfName() + "-" + System.currentTimeMillis();
        load(p, id);
        node.beginRun(id);
        JsonObject b = new JsonObject();
        b.addProperty("runId", id);
        b.addProperty("program", ProgramCodec.encode(p));
        node.broadcast(CoopMessages.PROGRAM, b);
        // The plan follows on the planner thread; until it arrives everyone waits on claims (planReady=false).
        replanAsync();
        node.broadcast(CoopMessages.START, new JsonObject());
    }

    @Override
    public boolean claim(int segment, int index) {
        Boolean local = localCheck(segment, index);
        if (local != null) return local;
        return node.claim(segment, index);
    }

    /**
     * Like {@link #claim} but never makes the game wait for the leader: the claim request goes out once, and the
     * answer is picked up here on a later call (usually the same tick: the leader is on this computer). Returns
     * TRUE (do it), FALSE (wait and ask again), or null (the leader has not answered yet: ask again next tick).
     * Call from the game thread only.
     */
    @Override
    public Boolean claimNow(int segment, int index) {
        Boolean local = localCheck(segment, index);
        if (local != null) return local;
        CoopNode n = node;
        String k = key(segment, index);
        String run = n.runId();
        ClaimPoll p = inflight.get(k);
        if (p != null && !p.run().equals(run)) {   // from an older round: forget it
            p.giveUp();
            p = null;
        }
        if (p == null) {
            if (inflight.size() > 4096) inflight.values().removeIf(q -> !q.run().equals(run) && q.giveUp());
            p = new ClaimPoll(n.claimAsync(segment, index), run, System.nanoTime());
            inflight.put(k, p);
        }
        Boolean r = p.poll(System.nanoTime());
        if (r != null) inflight.remove(k);
        return r;
    }

    /** The checks claim and claimNow share: an answer, or null when the leader has to decide. */
    private Boolean localCheck(int segment, int index) {
        if (!isActive()) return true;
        Job j;
        Plan pl;
        boolean ready;
        synchronized (lock) { j = jobByKey.get(key(segment, index)); pl = plan; ready = planReady; }
        if (j == null) return true; // personal action
        if (!ready) return false;   // shared action, but this round's plan has not arrived yet: wait
        CoopNode n = node;
        if (n.isDone(segment, index)) return false;
        String self = n.selfName();
        List<String> members = n.members();
        // Already granted to us (an answer that came in while we did something else): it is ours whatever a
        // newer plan says, or nobody would ever do it (the others skip what we hold).
        Map<String, Pos> at = positions(n, members);
        if (n.heldBySelf(segment, index)) return possibleNow(j, null, n, self, members, at);
        if (!possibleNow(j, pl, n, self, members, at)) return false;
        return null;
    }

    /** Ours (or nobody's), supports in place or ours, nobody with priority standing too close. */
    private boolean possibleNow(Job j, Plan pl, CoopNode n, String self, List<String> members, Map<String, Pos> at) {
        if (pl == null) pl = plan();   // owner check skipped (we hold the claim), deps still by the current plan
        else {
            String owner = pl.owner(j.seg(), j.idx());
            if (owner != null && !owner.equals(self) && members.contains(owner)) return false;
        }
        for (Job d : depsOf(j)) {
            if (!n.isDone(d.seg(), d.idx()) && !self.equals(pl.owner(d.seg(), d.idx()))) return false;
        }
        return Spacing.clear(j, self, members, at);
    }

    @Override
    public void markDone(int segment, int index) {
        CoopNode n = node;
        if (n == null || !n.isActive()) return;
        n.markDone(segment, index);
    }

    @Override
    public boolean handledByOther(int segment, int index) {
        if (!isActive()) return false;
        CoopNode n = node;
        if (n.handledByOther(segment, index)) return true;
        if (n.heldBySelf(segment, index)) return false;   // granted to us: ours to do
        Plan pl;
        synchronized (lock) { if (!jobByKey.containsKey(key(segment, index))) return false; pl = plan; }
        String owner = pl.owner(segment, index);
        return owner != null && !owner.equals(n.selfName()) && n.members().contains(owner);
    }

    // ------------------------------------------------------------ extras for the executor / inventory

    /** True once any member (this one included) finished this shared action in the current round. */
    public boolean isDone(int segment, int index) {
        CoopNode n = node;
        return n != null && n.isActive() && n.isDone(segment, index);
    }

    /** How many queued jobs {@link #nextReady} looks at past the first one. */
    static final int LOOK_AHEAD = 24;

    /**
     * Like {@link #next} but skips over jobs that cannot be done right now (a support another member places is not
     * there yet, or a team-mate with priority stands right there) to one of the next few that can, so the member
     * keeps building instead of standing still. Null when the queue is finished; the first open job when none of
     * the next few is possible either (then the executor waits on it as before).
     */
    public int[] nextReady() {
        CoopNode n = node;
        if (n == null || !n.isActive()) return null;
        List<Job> q;
        Plan pl;
        synchronized (lock) { q = plan.queue(n.selfName()); pl = plan; }
        String self = n.selfName();
        List<String> members = n.members();
        Map<String, Pos> at = positions(n, members);
        Job first = null;
        int looked = 0;
        for (Job j : q) {
            if (n.isDone(j.seg(), j.idx())) continue;
            if (first == null) first = j;
            if (possibleNow(j, pl, n, self, members, at)) return new int[]{j.seg(), j.idx()};
            if (++looked > LOOK_AHEAD) break;
        }
        return first == null ? null : new int[]{first.seg(), first.idx()};
    }

    /** Next action of this member's queue that is not done yet, as {segment, index}, or null when finished. */
    public int[] next() {
        CoopNode n = node;
        if (n == null || !n.isActive()) return null;
        List<Job> q;
        synchronized (lock) { q = plan.queue(n.selfName()); }
        for (Job j : q) if (!n.isDone(j.seg(), j.idx())) return new int[]{j.seg(), j.idx()};
        return null;
    }

    /** What each member still needs (from the leader's last "needs" message), itemId -> count. */
    public Map<String, Integer> myNeeds() {
        CoopNode n = node;
        if (n == null) return Map.of();
        synchronized (lock) { return needs.getOrDefault(n.selfName(), Map.of()); }
    }

    /** Group-wide chest lock so two members never restock from the same chest at once. */
    public boolean lockChest(int x, int y, int z) {
        CoopNode n = node;
        return n == null || !n.isActive() || n.tryLock(chestKey(x, y, z));
    }

    public void unlockChest(int x, int y, int z) {
        CoopNode n = node;
        if (n != null && n.isActive()) n.unlock(chestKey(x, y, z));
    }

    /**
     * Start repetition `r` (1, 2, ...) of the shared program: everyone clears done marks and claims (new run id on
     * the transport) and the leader re-partitions all the work. Idempotent: an older or equal round is ignored, so
     * every member may call it at the start of each repetition. Messages from an older round are dropped.
     */
    public void newRound(int r) {
        String id;
        synchronized (lock) {
            if (program == null || r <= round) return;
            round = r;
            runId = Rounds.runId(baseRunId, r);
            plan = Plan.empty();
            planReady = false;
            id = runId;
        }
        CoopNode n = node;
        if (n == null || !n.isActive()) return;
        n.beginRun(id);
        if (n.isLeader()) {
            JsonObject b = new JsonObject();
            b.addProperty("runId", baseRunId);
            b.addProperty("round", r);
            n.broadcast(ROUND, b);
            replanAsync();
        }
    }

    public int round() { synchronized (lock) { return round; } }

    private void onRound(JsonObject b) {
        try {
            String base = b.get("runId").getAsString();
            int r = b.get("round").getAsInt();
            synchronized (lock) { if (!Rounds.accept(baseRunId, round, base, r)) return; }
            newRound(r);
        } catch (RuntimeException e) {
            LOG.warn("Bad co-op round message: {}", e.toString());
        }
    }

    /** Current plan (read-only), e.g. for a HUD showing each member's share. */
    public Plan plan() { synchronized (lock) { return plan; } }

    // ------------------------------------------------------------ internals

    static String key(int seg, int idx) { return "a:" + seg + ":" + idx; }
    static String chestKey(int x, int y, int z) { return "chest:" + x + "," + y + "," + z; }

    private List<Job> depsOf(Job j) { synchronized (lock) { return deps.getOrDefault(j, List.of()); } }

    private static Map<String, Pos> positions(CoopNode n, List<String> members) {
        Map<String, Pos> out = new HashMap<>();
        String myDim = n.dimension(n.selfName());
        for (String m : members) {
            Pos p = Pos.of(n.position(m));
            String dim = n.dimension(m);
            if (p != null && (myDim == null || dim == null || myDim.equals(dim))) out.put(m, p);
        }
        return out;
    }

    private void load(MacroProgram p, String id) {
        List<Job> js = ProgramJobs.of(p);
        Map<String, Job> byKey = new HashMap<>();
        for (Job j : js) byKey.put(j.claimKey(), j);
        synchronized (lock) {
            program = p;
            baseRunId = id;
            round = 0;
            runId = id;
            jobs = js;
            jobByKey = byKey;
            deps = Dependencies.of(js);
            plan = Plan.empty();
            planReady = false;
        }
    }

    /**
     * Leader: partition the remaining work between the current members and tell everyone. Runs on the planner
     * thread ({@link #replanAsync}); a plan computed for a round that ended meanwhile is thrown away.
     */
    void replanAndShare() {
        CoopNode n = node;
        if (n == null || !n.isActive() || !n.isLeader()) return;
        List<Job> js;
        String forRun;
        int v;
        synchronized (lock) {
            if (program == null) return;
            js = jobs;
            forRun = runId;
            v = ++version;
        }
        List<String> members = n.members();
        Set<String> done = new HashSet<>();
        for (Job j : js) if (n.isDone(j.seg(), j.idx())) done.add(j.claimKey());
        Plan p = Partitioner.partition(v, js, members, positions(n, members), done);
        Map<String, Map<String, Integer>> nd = MaterialSplit.needs(p, done);
        synchronized (lock) {
            if (!forRun.equals(runId) || jobs != js || p.version < plan.version) return; // a newer round or plan won
            plan = p;
            needs = nd;
            planReady = true;
        }
        n.broadcast(CoopMessages.PLAN, planJson(p, forRun));
        n.broadcast(CoopMessages.NEEDS, needsJson(nd, forRun));
        LOG.info("Co-op plan v{}: {} jobs over {} members", p.version, p.totalJobs(), members.size());
    }

    private JsonObject planJson(Plan p, String runId) {
        JsonObject b = new JsonObject();
        b.addProperty("runId", runId);
        b.addProperty("version", p.version);
        JsonObject qs = new JsonObject();
        p.queues.forEach((m, q) -> {
            JsonArray arr = new JsonArray();
            for (Job j : q) { JsonArray a = new JsonArray(); a.add(j.seg()); a.add(j.idx()); arr.add(a); }
            qs.add(m, arr);
        });
        b.add("queues", qs);
        return b;
    }

    private JsonObject needsJson(Map<String, Map<String, Integer>> nd, String runId) {
        JsonObject b = new JsonObject();
        b.addProperty("runId", runId);
        nd.forEach((m, items) -> {
            JsonObject o = new JsonObject();
            items.forEach(o::addProperty);
            b.add(m, o);
        });
        return b;
    }

    private void onProgram(JsonObject b) {
        try {
            String id = b.get("runId").getAsString();
            MacroProgram p = ProgramCodec.decode(b.get("program").getAsString());
            load(p, id);
            CoopNode n = node;
            if (n != null) n.beginRun(id);
        } catch (RuntimeException e) {
            LOG.warn("Bad co-op program message: {}", e.toString());
        }
    }

    private void onPlan(JsonObject b) {
        try {
            synchronized (lock) {
                if (!runId.equals(b.get("runId").getAsString())) return;
                int v = b.get("version").getAsInt();
                if (v < plan.version) return;
                Map<String, List<Job>> qs = new LinkedHashMap<>();
                for (var e : b.getAsJsonObject("queues").entrySet()) {
                    List<Job> q = new ArrayList<>();
                    for (var el : e.getValue().getAsJsonArray()) {
                        JsonArray a = el.getAsJsonArray();
                        Job j = jobByKey.get(key(a.get(0).getAsInt(), a.get(1).getAsInt()));
                        if (j != null) q.add(j);
                    }
                    qs.put(e.getKey(), q);
                }
                plan = new Plan(v, qs);
                planReady = true;
                version = Math.max(version, v);
            }
        } catch (RuntimeException e) {
            LOG.warn("Bad co-op plan message: {}", e.toString());
        }
    }

    private void onNeeds(JsonObject b) {
        Map<String, Map<String, Integer>> nd = new HashMap<>();
        try {
            synchronized (lock) {
                if (b.has("runId") && !runId.equals(b.get("runId").getAsString())) return; // older round
            }
            for (var e : b.entrySet()) {
                if (e.getKey().equals("runId")) continue;
                Map<String, Integer> items = new TreeMap<>();
                for (var it : e.getValue().getAsJsonObject().entrySet()) items.put(it.getKey(), it.getValue().getAsInt());
                nd.put(e.getKey(), items);
            }
        } catch (RuntimeException e) {
            LOG.warn("Bad co-op needs message: {}", e.toString());
            return;
        }
        synchronized (lock) { needs = nd; }
    }

    private void onStart() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            MacroProgram p;
            synchronized (lock) { p = program; }
            if (p != null && Services.executor != null && !Services.executor.isRunning() && mc.player != null) {
                dev.buildingmod.macro.coop.background.BackgroundRun.closeFocusPause(mc);
                Services.executor.start(mc, p);
            }
        });
    }

    private void onStop(String from) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (Services.executor != null && Services.executor.isRunning()) {
                Services.executor.stop(mc, "Co-op run stopped by " + from);
            }
        });
    }

    /** Leader: stop everyone (e.g. when the leader's own run is stopped). */
    public void stopShared() {
        if (isLeader()) node.broadcast(CoopMessages.STOP, new JsonObject());
    }
}
