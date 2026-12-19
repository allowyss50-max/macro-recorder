package dev.buildingmod.macro.coop.plan;

import java.util.*;

/** Result of partitioning: each member's ordered queue, plus who owns each job. */
public final class Plan {
    public final int version;
    /** member -> ordered jobs (leader-chosen order: supports first, sweep away from neighbours). */
    public final Map<String, List<Job>> queues;
    private final Map<String, String> ownerByKey = new HashMap<>();
    private final Map<String, Job> jobByKey = new HashMap<>();

    public Plan(int version, Map<String, List<Job>> queues) {
        this.version = version;
        Map<String, List<Job>> q = new LinkedHashMap<>();
        queues.forEach((m, l) -> q.put(m, List.copyOf(l)));
        this.queues = Collections.unmodifiableMap(q);
        this.queues.forEach((m, l) -> l.forEach(j -> { ownerByKey.put(j.claimKey(), m); jobByKey.put(j.claimKey(), j); }));
    }

    public static Plan empty() { return new Plan(0, Map.of()); }

    public String owner(int seg, int idx) { return ownerByKey.get("a:" + seg + ":" + idx); }
    public Job job(int seg, int idx) { return jobByKey.get("a:" + seg + ":" + idx); }
    public List<Job> queue(String member) { return queues.getOrDefault(member, List.of()); }
    public int totalJobs() { return jobByKey.size(); }
}
