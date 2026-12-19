package dev.buildingmod.macro.coop.plan;

import java.util.*;

/**
 * "Supports first": a job depends on the latest EARLIER job (program order) that touches a block it relies on:
 * its own position (break before place, place before use), the block it is placed against, and the block below.
 * The recording was valid single-player, so program order already satisfies these; we only keep the edges.
 */
public final class Dependencies {
    private Dependencies() {}

    /** Map job -> jobs that must be done before it. Jobs must all be distinct. */
    public static Map<Job, List<Job>> of(List<Job> jobs) {
        List<Job> sorted = new ArrayList<>(jobs);
        sorted.sort(Comparator.comparingLong(Job::order));
        Map<Pos, Job> lastAt = new HashMap<>();
        Map<Job, List<Job>> deps = new HashMap<>();
        for (Job j : sorted) {
            LinkedHashSet<Job> d = new LinkedHashSet<>();
            add(d, lastAt.get(j.pos()));
            if (j.kind() == Job.Kind.PLACE) {
                if (j.against() != null) add(d, lastAt.get(j.against()));
                Job below = lastAt.get(j.pos().below());
                if (below != null && below.kind() == Job.Kind.PLACE) d.add(below);
            }
            deps.put(j, List.copyOf(d));
            lastAt.put(j.pos(), j);
        }
        return deps;
    }

    private static void add(Set<Job> d, Job j) { if (j != null) d.add(j); }
}
