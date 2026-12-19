package dev.buildingmod.macro.stats;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatsTest {
    @Test
    void countsBlocksByBaseId() {
        BuildStats s = BuildStats.start("house", 1000);
        s.addPlaced("minecraft:oak_stairs[facing=east]");
        s.addPlaced("minecraft:oak_stairs");
        s.addPlaced("minecraft:stone");
        assertEquals(3, s.placed);
        assertEquals(2, s.placedById.get("minecraft:oak_stairs"));
        assertEquals("minecraft:oak_stairs", s.topBlock());
        s.addBroken(true);
        s.addBroken(false);
        assertEquals(2, s.broken);
        assertEquals(1, s.cleared);
    }

    @Test
    void timeSplitsPausedAndCapsGaps() {
        BuildStats s = BuildStats.start("", 0);
        assertEquals("(no name)", s.name);
        s.addTime(50, false, 1000);
        s.addTime(60_000, false, 1000); // the game froze for a minute: counts 1 s
        s.addTime(500, true, 1000);
        s.addTime(-5, false, 1000);
        assertEquals(1050, s.activeMs);
        assertEquals(500, s.pausedMs);
    }

    @Test
    void rateAndTrivial() {
        BuildStats s = BuildStats.start("a", 0);
        assertTrue(s.isTrivial());
        s.activeMs = 120_000;
        s.placed = 200;
        assertEquals(100, s.blocksPerMinute(), 1e-9);
        assertEquals("100", StatsFormat.rate(s));
        assertFalse(s.isTrivial());
        s.activeMs = 4_000;
        assertEquals(0, s.blocksPerMinute());
        assertEquals("–", StatsFormat.rate(s));
    }

    @Test
    void formats() {
        assertEquals("1,234", StatsFormat.number(1234));
        assertEquals("4,500", StatsFormat.money(4500));
        assertEquals("12.50", StatsFormat.money(12.5));
        assertEquals("0 s", StatsFormat.duration(0));
        assertEquals("59 s", StatsFormat.duration(59_999));
        assertEquals("1 min 15 s", StatsFormat.duration(75_000));
        assertEquals("1 h 5 min", StatsFormat.duration(3_900_000));
    }

    @Test
    void resultAndCheckText() {
        BuildStats s = BuildStats.start("a", 0);
        assertEquals("Still building", StatsFormat.result(s));
        assertEquals("", StatsFormat.check(s));
        s.result = BuildStats.Result.STOPPED;
        s.reason = "Low health";
        assertEquals("Stopped: Low health", StatsFormat.result(s));
        s.checked = 100;
        assertEquals("all 100 blocks right", StatsFormat.check(s));
        s.wrong = 5;
        s.fixed = 4;
        s.stillWrong = 1;
        assertEquals("5 wrong, 4 fixed, 1 still wrong", StatsFormat.check(s));
    }

    @Test
    void chatSummaryMentionsMoneyOnlyWhenSpent() {
        BuildStats s = BuildStats.start("house", 0);
        s.result = BuildStats.Result.FINISHED;
        s.placed = 1234;
        s.activeMs = 750_000;
        String t = StatsFormat.chatSummary(s);
        assertTrue(t.contains("\"house\""), t);
        assertTrue(t.contains("1,234 blocks placed"), t);
        assertTrue(t.contains("12 min 30 s"), t);
        assertFalse(t.contains("/shop"), t);
        s.moneySpent = 4500;
        assertTrue(StatsFormat.chatSummary(s).contains("spent 4,500 on /shop"));
    }

    @Test
    void totals() {
        BuildStats a = BuildStats.start("a", 0);
        a.placed = 10;
        a.activeMs = 1000;
        a.moneySpent = 5;
        BuildStats b = BuildStats.start("b", 0);
        b.placed = 5;
        b.broken = 2;
        StatsFormat.Totals t = StatsFormat.totals(List.of(a, b));
        assertEquals(2, t.builds());
        assertEquals(15, t.placed());
        assertEquals(2, t.broken());
        assertEquals(5, t.money(), 1e-9);
    }

    @Test
    void storeSavesLoadsAndMarksInterrupted(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("build_stats.json");
        StatsStore st = new StatsStore(f);
        BuildStats done = BuildStats.start("old", 1);
        done.result = BuildStats.Result.FINISHED;
        done.addPlaced("minecraft:stone");
        BuildStats live = BuildStats.start("new", 2);
        st.upsert(done);
        st.upsert(live);
        st.save();

        StatsStore back = new StatsStore(f);
        back.load();
        List<BuildStats> all = back.all();
        assertEquals(2, all.size());
        assertEquals("new", all.get(0).name);
        assertEquals(BuildStats.Result.INTERRUPTED, all.get(0).result, "running when the game closed");
        assertEquals(BuildStats.Result.FINISHED, all.get(1).result);
        assertEquals(1, all.get(1).placedById.get("minecraft:stone"));
    }

    @Test
    void storeKeepsNewestFirstAndTrims() {
        StatsStore st = new StatsStore(null);
        BuildStats first = BuildStats.start("first", 0);
        st.upsert(first);
        for (int i = 0; i < StatsStore.MAX + 5; i++) st.upsert(BuildStats.start("b" + i, i));
        assertEquals(StatsStore.MAX, st.all().size());
        assertFalse(st.all().contains(first));
        BuildStats again = st.all().get(10);
        st.upsert(again);
        assertSame(again, st.all().get(0));
        assertEquals(StatsStore.MAX, st.all().size());
    }

    @Test
    void resumableFindsUnfinishedBuildWithSameName() {
        StatsStore st = new StatsStore(null);
        BuildStats a = BuildStats.start("house", 1000);
        a.result = BuildStats.Result.INTERRUPTED;
        st.upsert(a);
        st.upsert(BuildStats.start("other", 2000));
        assertSame(a, st.resumable("house", 5000, 10_000));
        assertNull(st.resumable("house", 50_000, 10_000), "too old");
        assertNull(st.resumable("nope", 5000, 10_000));
        BuildStats b = BuildStats.start("house", 3000);
        b.result = BuildStats.Result.FINISHED;
        st.upsert(b);
        assertNull(st.resumable("house", 5000, 10_000), "the newest one finished: start a new entry");
    }

    @Test
    void brokenFileStartsEmpty(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("build_stats.json");
        Files.writeString(f, "{ not json");
        StatsStore st = new StatsStore(f);
        st.load();
        assertTrue(st.all().isEmpty());
    }
}
