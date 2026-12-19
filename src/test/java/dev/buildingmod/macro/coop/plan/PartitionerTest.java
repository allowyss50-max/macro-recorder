package dev.buildingmod.macro.coop.plan;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PartitionerTest {
    /** A floor w x d at y=64 then a wall row on top, placed in recording order; placements rest on the block below. */
    static List<Job> floorAndWall(int w, int d) {
        List<Job> jobs = new ArrayList<>();
        int i = 0;
        for (int x = 0; x < w; x++) for (int z = 0; z < d; z++)
            jobs.add(new Job(0, i++, Job.Kind.PLACE, new Pos(x, 64, z), new Pos(x, 63, z), "minecraft:stone"));
        for (int x = 0; x < w; x++)
            jobs.add(new Job(0, i++, Job.Kind.PLACE, new Pos(x, 65, 0), new Pos(x, 64, 0), "minecraft:cobblestone"));
        return jobs;
    }

    static Plan split(List<Job> jobs, String... members) {
        return Partitioner.partition(1, jobs, List.of(members), Map.of(), Set.of());
    }

    @Test void everyJobAssignedExactlyOnce() {
        List<Job> jobs = floorAndWall(20, 6);
        Plan p = split(jobs, "A", "B", "C");
        assertEquals(jobs.size(), p.totalJobs());
        Set<String> seen = new HashSet<>();
        p.queues.values().forEach(q -> q.forEach(j -> assertTrue(seen.add(j.claimKey()))));
        assertEquals(jobs.size(), seen.size());
    }

    @Test void workIsBalanced() {
        Plan p = split(floorAndWall(30, 5), "A", "B", "C");
        int min = Integer.MAX_VALUE, max = 0;
        for (List<Job> q : p.queues.values()) { min = Math.min(min, q.size()); max = Math.max(max, q.size()); }
        assertTrue(max - min <= 6, "sizes " + min + ".." + max); // one column slice is 5-6 jobs
    }

    @Test void slabsDoNotOverlapAlongLongAxis() {
        Plan p = split(floorAndWall(30, 5), "A", "B", "C");
        int prevMax = Integer.MIN_VALUE;
        for (String m : List.of("A", "B", "C")) {
            IntSummaryStatistics xs = p.queue(m).stream().mapToInt(j -> j.pos().x()).summaryStatistics();
            assertTrue(xs.getMin() > prevMax, m + " overlaps previous slab");
            prevMax = xs.getMax();
        }
    }

    @Test void supportsComeFirstInEachQueue() {
        List<Job> jobs = floorAndWall(12, 3);
        Plan p = split(jobs, "A", "B");
        Map<Job, List<Job>> deps = Dependencies.of(jobs);
        for (List<Job> q : p.queues.values()) {
            Map<Job, Integer> at = new HashMap<>();
            for (int i = 0; i < q.size(); i++) at.put(q.get(i), i);
            for (Job j : q) for (Job d : deps.get(j)) if (at.containsKey(d)) assertTrue(at.get(d) < at.get(j));
            // bottom layer before the wall
            int firstWall = -1, lastFloor = -1;
            for (int i = 0; i < q.size(); i++) {
                if (q.get(i).pos().y() == 65 && firstWall < 0) firstWall = i;
                if (q.get(i).pos().y() == 64) lastFloor = i;
            }
            if (firstWall >= 0) assertTrue(lastFloor < firstWall);
        }
    }

    @Test void breaksBeforePlacesAtSamePos() {
        List<Job> jobs = List.of(
                new Job(0, 0, Job.Kind.BREAK, new Pos(0, 64, 0), null, "minecraft:dirt"),
                new Job(0, 1, Job.Kind.PLACE, new Pos(0, 64, 0), new Pos(0, 63, 0), "minecraft:stone"),
                new Job(0, 2, Job.Kind.USE, new Pos(0, 64, 0), null, ""));
        Plan p = split(jobs, "A");
        assertEquals(List.of(0, 1, 2), p.queue("A").stream().map(Job::idx).toList());
    }

    @Test void moreMembersThanColumnsLeavesSomeIdle() {
        List<Job> jobs = floorAndWall(2, 1);
        Plan p = split(jobs, "A", "B", "C", "D");
        long busy = p.queues.values().stream().filter(q -> !q.isEmpty()).count();
        assertEquals(2, busy);
        assertEquals(jobs.size(), p.totalJobs());
    }

    @Test void slabsGoToNearestMembers() {
        List<Job> jobs = floorAndWall(20, 2);
        Map<String, Pos> pos = Map.of("A", new Pos(19, 64, 0), "B", new Pos(0, 64, 0));
        Plan p = Partitioner.partition(1, jobs, List.of("A", "B"), pos, Set.of());
        assertTrue(p.queue("B").get(0).pos().x() < 10);
        assertTrue(p.queue("A").get(0).pos().x() >= 10);
    }

    @Test void rebalanceSkipsDoneAndUsesRemainingMembers() {
        List<Job> jobs = floorAndWall(20, 3);
        Plan p1 = split(jobs, "A", "B", "C");
        Set<String> done = new HashSet<>();
        p1.queue("A").stream().limit(5).forEach(j -> done.add(j.claimKey()));
        Plan p2 = Partitioner.partition(2, jobs, List.of("A", "C"), Map.of(), done); // B dropped
        assertEquals(jobs.size() - 5, p2.totalJobs());
        assertTrue(p2.queue("B").isEmpty());
        for (String k : done) assertNull(p2.owner(Integer.parseInt(k.split(":")[1]), Integer.parseInt(k.split(":")[2])));
    }

    @Test void segmentsAreSplitSeparately() {
        List<Job> jobs = new ArrayList<>(floorAndWall(10, 1));
        for (int x = 0; x < 10; x++)
            jobs.add(new Job(1, x, Job.Kind.PLACE, new Pos(1000 + x, 70, 0), new Pos(1000 + x, 69, 0), "minecraft:glass"));
        Plan p = split(jobs, "A", "B");
        for (String m : List.of("A", "B")) {
            List<Job> q = p.queue(m);
            assertTrue(q.stream().anyMatch(j -> j.seg() == 1), m + " gets work in segment 1");
            int lastSeg0 = -1, firstSeg1 = Integer.MAX_VALUE;
            for (int i = 0; i < q.size(); i++) {
                if (q.get(i).seg() == 0) lastSeg0 = i;
                else firstSeg1 = Math.min(firstSeg1, i);
            }
            assertTrue(lastSeg0 < firstSeg1, "segment order kept");
        }
    }

    @Test void emptyMembersOrJobs() {
        assertEquals(0, split(List.of(), "A").totalJobs());
        assertEquals(0, Partitioner.partition(1, floorAndWall(3, 3), List.of(), Map.of(), Set.of()).totalJobs());
    }
}
