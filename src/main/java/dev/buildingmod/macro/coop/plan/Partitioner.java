package dev.buildingmod.macro.coop.plan;

import java.util.*;

/**
 * Splits shared block jobs between members so they stay apart and finish together.
 *
 * Per segment: cut the build into vertical slabs along its longer horizontal axis, with equal estimated work
 * (never splitting one column, so supports mostly stay with one member). Slabs are matched to members in
 * position order along that axis (crossing-free matching, minimal total walk). Inside a slab: breaks first
 * (top down), then places/uses layer by layer bottom up; each layer is swept along the axis in the SAME
 * direction by everyone, so neighbours stay about one slab width apart, with a serpentine on the other axis.
 * Dependencies inside a queue are then enforced with a stable topological sort.
 */
public final class Partitioner {
    private Partitioner() {}

    public static Plan partition(int version, List<Job> jobs, List<String> members, Map<String, Pos> positions,
                                 Set<String> doneKeys) {
        Map<String, List<Job>> queues = new LinkedHashMap<>();
        for (String m : members) queues.put(m, new ArrayList<>());
        if (members.isEmpty()) return new Plan(version, queues);

        List<Job> todo = new ArrayList<>();
        for (Job j : jobs) if (!doneKeys.contains(j.claimKey())) todo.add(j);
        Map<Job, List<Job>> deps = Dependencies.of(jobs);

        TreeMap<Integer, List<Job>> bySeg = new TreeMap<>();
        for (Job j : todo) bySeg.computeIfAbsent(j.seg(), k -> new ArrayList<>()).add(j);

        Map<String, Pos> at = new HashMap<>(positions);
        for (List<Job> segJobs : bySeg.values()) {
            Map<String, List<Job>> part = partitionSegment(segJobs, members, at);
            for (var e : part.entrySet()) {
                List<Job> ordered = topoOrder(e.getValue(), deps);
                queues.get(e.getKey()).addAll(ordered);
                if (!ordered.isEmpty()) at.put(e.getKey(), ordered.get(ordered.size() - 1).pos());
            }
        }
        return new Plan(version, queues);
    }

    static boolean xAxis(List<Job> jobs) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Job j : jobs) {
            minX = Math.min(minX, j.pos().x()); maxX = Math.max(maxX, j.pos().x());
            minZ = Math.min(minZ, j.pos().z()); maxZ = Math.max(maxZ, j.pos().z());
        }
        return maxX - minX >= maxZ - minZ;
    }

    static int axis(Pos p, boolean x) { return x ? p.x() : p.z(); }
    static int perp(Pos p, boolean x) { return x ? p.z() : p.x(); }

    static Map<String, List<Job>> partitionSegment(List<Job> jobs, List<String> members, Map<String, Pos> at) {
        boolean x = xAxis(jobs);
        // Work per axis coordinate (a "column slice").
        TreeMap<Integer, List<Job>> slices = new TreeMap<>();
        for (Job j : jobs) slices.computeIfAbsent(axis(j.pos(), x), k -> new ArrayList<>()).add(j);
        double total = 0;
        for (Job j : jobs) total += CostModel.work(j) + CostModel.WALK_ONE_BLOCK;

        int k = Math.min(members.size(), slices.size());
        List<List<Job>> slabs = new ArrayList<>();
        List<Job> cur = new ArrayList<>();
        double acc = 0, target = total / k;
        int remainingSlices = slices.size();
        for (List<Job> slice : slices.values()) {
            double w = 0;
            for (Job j : slice) w += CostModel.work(j) + CostModel.WALK_ONE_BLOCK;
            int slabsLeft = k - slabs.size();
            // Close the slab when adding this slice overshoots the target more than stopping short,
            // or when every remaining slab needs at least one slice.
            boolean mustClose = !cur.isEmpty() && remainingSlices < slabsLeft;
            boolean better = !cur.isEmpty() && slabsLeft > 1
                    && Math.abs(acc + w - target * (slabs.size() + 1)) > Math.abs(acc - target * (slabs.size() + 1));
            if (mustClose || better) { slabs.add(cur); cur = new ArrayList<>(); }
            cur.addAll(slice);
            acc += w;
            remainingSlices--;
        }
        if (!cur.isEmpty()) slabs.add(cur);

        // Match slabs (ascending along the axis) to members sorted by their position on that axis.
        List<String> order = new ArrayList<>(members);
        Integer fallback = slices.firstKey();
        order.sort(Comparator.comparingInt((String m) -> at.get(m) == null ? fallback + members.indexOf(m) * 1000
                : axis(at.get(m), x)).thenComparingInt(members::indexOf));
        // Only the k members closest to the work get a slab when there are fewer slabs than members.
        List<String> chosen = pickContiguous(order, slabs.size(), at, slabs, x);

        Map<String, List<Job>> out = new LinkedHashMap<>();
        for (String m : members) out.put(m, new ArrayList<>());
        for (int i = 0; i < slabs.size(); i++) out.get(chosen.get(i)).addAll(sweep(slabs.get(i), x));
        return out;
    }

    /** Choose k members (keeping their axis order) minimising the walk to their slabs. */
    private static List<String> pickContiguous(List<String> order, int k, Map<String, Pos> at, List<List<Job>> slabs,
                                               boolean x) {
        if (order.size() == k) return order;
        List<String> best = order.subList(0, k);
        double bestCost = Double.MAX_VALUE;
        for (int s = 0; s + k <= order.size(); s++) {
            double c = 0;
            for (int i = 0; i < k; i++) c += CostModel.travel(at.get(order.get(s + i)), slabs.get(i).get(0).pos());
            if (c < bestCost) { bestCost = c; best = order.subList(s, s + k); }
        }
        return new ArrayList<>(best);
    }

    /** Breaks top-down first, then place/use bottom-up; each layer by axis then serpentine perpendicular. */
    static List<Job> sweep(List<Job> slab, boolean x) {
        List<Job> breaks = new ArrayList<>(), builds = new ArrayList<>();
        for (Job j : slab) (j.kind() == Job.Kind.BREAK ? breaks : builds).add(j);
        Comparator<Job> layer = (a, b) -> {
            int c = Integer.compare(axis(a.pos(), x), axis(b.pos(), x));
            if (c != 0) return c;
            boolean flip = (axis(a.pos(), x) & 1) != 0;
            c = Integer.compare(perp(a.pos(), x), perp(b.pos(), x));
            if (flip) c = -c;
            return c != 0 ? c : Long.compare(a.order(), b.order());
        };
        breaks.sort(Comparator.comparingInt((Job j) -> -j.pos().y()).thenComparing(layer));
        builds.sort(Comparator.comparingInt((Job j) -> j.pos().y()).thenComparing(layer));
        List<Job> out = new ArrayList<>(breaks);
        out.addAll(builds);
        return out;
    }

    /** Stable topological order: keeps the preferred order, but moves a job after its in-queue dependencies. */
    static List<Job> topoOrder(List<Job> preferred, Map<Job, List<Job>> deps) {
        Set<Job> inQueue = new HashSet<>(preferred);
        Map<Job, Integer> rank = new HashMap<>();
        for (int i = 0; i < preferred.size(); i++) rank.put(preferred.get(i), i);
        Map<Job, Integer> missing = new HashMap<>();
        Map<Job, List<Job>> dependents = new HashMap<>();
        for (Job j : preferred) {
            int n = 0;
            for (Job d : deps.getOrDefault(j, List.of())) {
                if (inQueue.contains(d)) { n++; dependents.computeIfAbsent(d, q -> new ArrayList<>()).add(j); }
            }
            missing.put(j, n);
        }
        PriorityQueue<Job> ready = new PriorityQueue<>(Comparator.comparingInt(rank::get));
        for (Job j : preferred) if (missing.get(j) == 0) ready.add(j);
        List<Job> out = new ArrayList<>(preferred.size());
        while (!ready.isEmpty()) {
            Job j = ready.poll();
            out.add(j);
            for (Job t : dependents.getOrDefault(j, List.of())) if (missing.merge(t, -1, Integer::sum) == 0) ready.add(t);
        }
        if (out.size() < preferred.size()) { // cycle cannot happen with program-order deps; be safe anyway
            for (Job j : preferred) if (!out.contains(j)) out.add(j);
        }
        return out;
    }
}
