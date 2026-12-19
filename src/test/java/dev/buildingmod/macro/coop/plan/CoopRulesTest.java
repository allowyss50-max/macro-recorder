package dev.buildingmod.macro.coop.plan;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CoopRulesTest {
    static Job place(int x, int y, int z) { return new Job(0, 0, Job.Kind.PLACE, new Pos(x, y, z), null, "minecraft:stone"); }

    @Test void neverPlaceWhereSomeoneStands() {
        List<String> m = List.of("A", "B");
        assertFalse(Spacing.clear(place(5, 64, 5), "A", m, Map.of("B", new Pos(5, 64, 5))));
        assertFalse(Spacing.clear(place(5, 65, 5), "A", m, Map.of("B", new Pos(5, 64, 5)))); // head
    }

    @Test void laterMemberYieldsWhenClose() {
        List<String> m = List.of("A", "B");
        Map<String, Pos> pos = Map.of("A", new Pos(0, 64, 0), "B", new Pos(2, 64, 0));
        assertTrue(Spacing.clear(place(1, 63, 1), "A", m, pos));   // A has priority
        assertFalse(Spacing.clear(place(1, 63, 1), "B", m, pos));  // B waits
        assertTrue(Spacing.clear(place(9, 63, 0), "B", m, pos));   // far from A
    }

    @Test void costModelPrefersFlat() {
        Pos a = new Pos(0, 64, 0);
        assertEquals(0, CostModel.travel(a, new Pos(3, 64, 0)), 1e-9); // within reach
        assertTrue(CostModel.travel(a, new Pos(0, 74, 0)) > CostModel.travel(a, new Pos(10, 64, 0)));
        assertTrue(CostModel.travel(a, new Pos(30, 64, 0)) < 30 * CostModel.WALK_ONE_BLOCK);    // sprinting
    }

    @Test void needsPerMember() {
        List<Job> jobs = PartitionerTest.floorAndWall(10, 2);
        Plan p = Partitioner.partition(1, jobs, List.of("A", "B"), Map.of(), Set.of());
        var needs = MaterialSplit.needs(p, Set.of());
        int stone = needs.values().stream().mapToInt(n -> n.getOrDefault("minecraft:stone", 0)).sum();
        int cobble = needs.values().stream().mapToInt(n -> n.getOrDefault("minecraft:cobblestone", 0)).sum();
        assertEquals(20, stone);
        assertEquals(10, cobble);
        String first = p.queue("A").get(0).claimKey();
        assertEquals(needs.get("A").values().stream().mapToInt(i -> i).sum() - 1,
                MaterialSplit.needs(p, Set.of(first)).get("A").values().stream().mapToInt(i -> i).sum());
    }

    @Test void chestsAreSplitWithoutOverpromising() {
        Map<String, Map<String, Integer>> needs = new LinkedHashMap<>();
        needs.put("A", Map.of("stone", 64));
        needs.put("B", Map.of("stone", 64));
        Map<String, Map<String, Integer>> stock = new LinkedHashMap<>();
        stock.put("c1", Map.of("stone", 64));
        stock.put("c2", Map.of("stone", 100));
        List<MaterialSplit.Take> takes = MaterialSplit.allocate(needs, stock);
        Map<String, Set<String>> chestsBy = new HashMap<>();
        Map<String, Integer> fromChest = new HashMap<>();
        for (var t : takes) {
            chestsBy.computeIfAbsent(t.member(), k -> new HashSet<>()).add(t.chest());
            fromChest.merge(t.chest(), t.count(), Integer::sum);
        }
        assertEquals(1, chestsBy.get("A").size());
        assertEquals(1, chestsBy.get("B").size());
        assertNotEquals(chestsBy.get("A"), chestsBy.get("B"));
        assertTrue(fromChest.get("c1") <= 64 && fromChest.get("c2") <= 100);
    }

    @Test void shortStockIsSharedNotOverpromised() {
        var takes = MaterialSplit.allocate(Map.of("A", Map.of("glass", 50), "B", Map.of("glass", 50)),
                Map.of("c", Map.of("glass", 60)));
        assertEquals(60, takes.stream().mapToInt(MaterialSplit.Take::count).sum());
    }
}
