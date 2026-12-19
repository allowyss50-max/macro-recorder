package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.api.v4.V4Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.coop.panel.TeamPanelInit;
import dev.buildingmod.macro.coop.panel.TeamStatus;
import dev.buildingmod.macro.stats.BuildStats;
import dev.buildingmod.macro.stats.StatsFormat;
import dev.buildingmod.macro.stats.StatsInit;
import dev.buildingmod.macro.stats.StatsStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * TEST_GUIDE "v4 – Build stats" (S1–S9, here BS1–BS9) and the one-window part of "v4 – Team panel"
 * (T1, T2, T6, here TM1, TM2, TM6). The co-op rows of the team panel (T3–T5, T7) are in CoopTest (J6).
 */
@SuppressWarnings("UnstableApiUsage")
final class PartStatsTeam extends TestWorld {
    private static final BlockPos FEET = new BlockPos(0, Y, 0);

    @Override
    void run() {
        boolean clearFirst = Settings.clearAreaFirst;
        boolean checkEnd = Settings.checkBuildAtEnd;
        boolean autoFix = Settings.autoFixBuild;
        Settings.clearAreaFirst = false;
        try {
            stats();
            team();
        } finally {
            Settings.clearAreaFirst = clearFirst;
            Settings.checkBuildAtEnd = checkEnd;
            Settings.autoFixBuild = autoFix;
            c.runOnClient(mc -> {
                if (Services.executor.isRunning()) Services.executor.stop(mc, "test cleanup");
            });
            Kit.closeScreen(c);
        }
    }

    // ---- build stats ---------------------------------------------------------------------------------

    private void stats() {
        Checks.check("BS1", "Build stats: P → Tools → ≡ Build stats with no builds shows an empty list", () -> {
            Checks.expect(c.computeOnClient(mc -> StatsInit.store() != null), "the build stats module did not load");
            c.runOnClient(mc -> StatsInit.store().clear());
            openStats();
            Checks.expect(!c.computeOnClient(mc -> deleteAllActive()), "✖ Delete all is active with no builds");
            Kit.closeScreen(c);
        });

        Checks.check("BS2", "Build stats: a finished build gives a \"Done! … blocks placed in … \" summary", () -> {
            reset();
            run(row("bs2"), 20 * 10);
            BuildStats s = newest();
            Checks.expect(s != null && s.name.equals("bs2"), "no entry for the build: " + names());
            Checks.expect(s.result == BuildStats.Result.FINISHED, "result " + s.result + " " + s.reason);
            Checks.expect(s.placed == 3, "placed " + s.placed + " (want 3)");
            String line = c.computeOnClient(mc -> StatsFormat.chatSummary(s));
            Checks.expect(line.contains("Done!") && line.contains("3 blocks placed in"), "chat line: " + line);
        });

        Checks.check("BS3", "Build stats: the build is on top with ✔, blocks, time and Most used", () -> {
            openStats();
            BuildStats s = c.computeOnClient(mc -> StatsInit.store().all().get(0));
            Checks.expect(s.name.equals("bs2") && s.result == BuildStats.Result.FINISHED, "top: " + s.name + " " + s.result);
            Checks.expect(Integer.valueOf(3).equals(s.placedById.get("minecraft:stone")), "most used: " + s.placedById);
            Checks.expect(s.activeMs > 0, "time building is 0");
            Checks.expect(s.moneySpent < 0.005, "money without shopping: " + s.moneySpent);
            Kit.closeScreen(c);
        });

        Checks.check("BS4", "Build stats: a 2 s pause (P+Space) and the pause menu are not building time", () -> {
            reset();
            MacroProgram p = row("bs4");
            c.runOnClient(mc -> {
                Services.executor.start(mc, p);
                Services.executor.pause();
            });
            waitMs(2_000);
            // the singleplayer pause menu: the executor waits, so it is not building time either
            c.runOnClient(mc -> Services.executor.resume());
            c.setScreen(() -> new PauseScreen(true));
            c.waitTicks(3);
            boolean menuPaused = c.computeOnClient(Minecraft::isPaused);
            waitMs(2_000);
            Kit.closeScreen(c);
            Checks.expect(Kit.waitUntil(c, 20 * 10, () -> !Kit.running()), "the build did not finish");
            BuildStats s = newest();
            Checks.expect(s.name.equals("bs4") && s.result == BuildStats.Result.FINISHED, "entry: " + s.name + " " + s.result);
            Checks.expect(s.pausedMs >= 1_500, "paused time " + s.pausedMs + " ms after a 2 s pause");
            if (menuPaused) {
                Checks.expect(s.pausedMs >= 3_000, "paused " + s.pausedMs + " ms: the 2 s in the pause menu were not counted as paused");
                Checks.expect(s.activeMs < 1_500, "time building " + s.activeMs + " ms counts the pause menu");
            } else {
                Checks.expect(s.activeMs < 3_500, "time building " + s.activeMs + " ms");
            }
            String time = StatsFormat.duration(s.activeMs) + " (+ " + StatsFormat.duration(s.pausedMs) + " paused)";
            Checks.LOG.info("[CHECK] BS4 time building: {} (pause menu froze the world: {})", time, menuPaused);
        });

        Checks.check("BS5", "Build stats: money the shop took during the build is counted", () -> {
            reset();
            MacroProgram p = row("bs5");
            c.runOnClient(mc -> {
                Services.executor.start(mc, p);
                Services.executor.pause();
            });
            c.waitTicks(3);
            // what ResupplyTask does after a /shop purchase
            c.runOnClient(mc -> ItemSources.addSpent(12.5));
            c.waitTicks(3);
            c.runOnClient(mc -> Services.executor.resume());
            Checks.expect(Kit.waitUntil(c, 20 * 10, () -> !Kit.running()), "the build did not finish");
            BuildStats s = newest();
            Checks.expect(s.name.equals("bs5"), "entry: " + s.name);
            Checks.expect(Math.abs(s.moneySpent - 12.5) < 0.001, "money " + s.moneySpent + " (want 12.5)");
        });

        Checks.check("BS6", "Build stats: P+X after a few blocks: gold ■ \"Stopped: Stopped by you\"", () -> {
            reset();
            RunListener pauser = pauseAfterBlocks(1);
            c.runOnClient(mc -> V4Services.listeners.add(pauser));
            try {
                MacroProgram p = row("bs6");
                c.runOnClient(mc -> Services.executor.start(mc, p));
                Checks.expect(Kit.waitUntil(c, 20 * 5, () -> Services.executor.isPaused()), "never placed a block");
                Kit.combo(c, InputConstants.KEY_X);
            } finally {
                c.runOnClient(mc -> V4Services.listeners.remove(pauser));
            }
            Checks.expect(!c.computeOnClient(mc -> Kit.running()), "P+X did not stop the build");
            BuildStats s = newest();
            Checks.expect(s != null && s.name.equals("bs6"), "no entry: " + names());
            Checks.expect(s.result == BuildStats.Result.STOPPED, "result " + s.result);
            String r = StatsFormat.result(s);
            Checks.expect(r.equals("Stopped: Stopped by you"), "shows \"" + r + "\"");
            Checks.expect(s.placed >= 1, "blocks placed " + s.placed);
            String line = c.computeOnClient(mc -> StatsFormat.chatSummary(s));
            Checks.expect(line.startsWith("§e"), "chat line not yellow: " + line);
        });

        Checks.check("BS7", "Build stats: a build running when the game closes shows ⚠ \"The game closed before the end\" with its blocks", () -> {
            reset();
            RunListener pauser = pauseAfterBlocks(1);
            c.runOnClient(mc -> V4Services.listeners.add(pauser));
            try {
                MacroProgram p = row("bs7");
                c.runOnClient(mc -> Services.executor.start(mc, p));
                Checks.expect(Kit.waitUntil(c, 20 * 5, () -> Services.executor.isPaused()), "never placed a block");
            } finally {
                c.runOnClient(mc -> V4Services.listeners.remove(pauser));
            }
            // What Minecraft does when the window is closed (Alt+F4): CLIENT_STOPPING, then no more ticks.
            c.runOnClient(mc -> StatsInit.recorder().gameClosing());
            // What the next game start reads.
            StatsStore next = new StatsStore(ConfigPaths.root().resolve("build_stats.json"));
            next.load();
            c.runOnClient(mc -> Services.executor.stop(mc, "test"));
            BuildStats s = next.all().isEmpty() ? null : next.all().get(0);
            Checks.expect(s != null && s.name.equals("bs7"), "the running build was not saved: "
                    + next.all().stream().map(b -> b.name).toList());
            Checks.expect(s.result == BuildStats.Result.INTERRUPTED, "result after a restart: " + s.result);
            Checks.expect(StatsFormat.result(s).equals("The game closed before the end"), StatsFormat.result(s));
            Checks.expect(s.placed >= 1, "the saved build has " + s.placed + " blocks (the blocks placed before closing were lost)");
        });

        Checks.check("BS8", "Build stats: \"Check the build at the end\" finds and fixes a broken block: 1 wrong, 1 fixed", () -> {
            reset();
            Settings.checkBuildAtEnd = true;
            Settings.autoFixBuild = true;
            Checks.expect(c.computeOnClient(mc -> V4Services.checker != null), "the build check module did not load");
            // 10 blocks; pause after the 9th, then break the 1st. It must be older than the executor's own
            // "placement taken back by the server" recheck (6 steps), or the executor puts it back at once.
            RunListener pauser = pauseAfterBlocks(9);
            c.runOnClient(mc -> V4Services.listeners.add(pauser));
            try {
                List<MacroAction> acts = new ArrayList<>();
                for (int z = 3; z >= 2; z--) for (int x = -2; x <= 2; x++) acts.add(Progs.place(x, 0, z, "minecraft:stone"));
                MacroProgram p = Progs.at("bs8", FEET, acts);
                c.runOnClient(mc -> Services.executor.start(mc, p));
                Checks.expect(Kit.waitUntil(c, 20 * 10, () -> Services.executor.isPaused()), "never placed 9 blocks");
            } finally {
                c.runOnClient(mc -> V4Services.listeners.remove(pauser));
            }
            // break the first block (x = -2, z = 3) while the build is paused, then let it finish
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.block(server, new BlockPos(-2, Y, 3)).equals("minecraft:stone")),
                    "first block not on the server");
            Kit.cmd(server, "setblock -2 " + Y + " 3 minecraft:air");
            c.waitTicks(10);
            c.runOnClient(mc -> Services.executor.resume());
            Checks.expect(Kit.waitUntil(c, 20 * 20, () -> !Kit.running()), "the build did not finish");
            BuildStats s = newest();
            Checks.expect(s.name.equals("bs8"), "entry: " + s.name);
            Checks.expect(s.result == BuildStats.Result.FINISHED, "result " + s.result + " " + s.reason);
            String check = StatsFormat.check(s);
            Checks.expect(check.equals("1 wrong, 1 fixed"), "build check line: \"" + check + "\" (checked " + s.checked + ")");
            Checks.expect(Kit.block(server, new BlockPos(-2, Y, 3)).equals("minecraft:stone"), "the broken block was not put back");
        });

        Checks.check("BS9", "Build stats: ✖ Delete twice removes one build, ✖ Delete all twice empties the list", () -> {
            openStats();
            int before = c.computeOnClient(mc -> StatsInit.store().all().size());
            Checks.expect(before >= 2, "only " + before + " builds to delete");
            Kit.click(c, "✖ Delete");
            Checks.expect(c.computeOnClient(mc -> StatsInit.store().all().size()) == before, "deleted without asking");
            Kit.click(c, "Sure?");
            int after = c.computeOnClient(mc -> StatsInit.store().all().size());
            Checks.expect(after == before - 1, before + " builds, then " + after + " after Delete + Sure?");
            Kit.click(c, "✖ Delete all");
            Checks.expect(c.computeOnClient(mc -> StatsInit.store().all().size()) == after, "deleted all without asking");
            Kit.click(c, "Sure? All?");
            int left = c.computeOnClient(mc -> StatsInit.store().all().size());
            Checks.expect(left == 0, left + " builds left after Delete all");
            StatsStore disk = new StatsStore(ConfigPaths.root().resolve("build_stats.json"));
            disk.load();
            Checks.expect(disk.all().isEmpty(), "the file still has " + disk.all().size() + " builds");
            Kit.closeScreen(c);
        });
    }

    // ---- team panel (one window, co-op off) -------------------------------------------------------------

    private void team() {
        Checks.check("TM1", "Team: co-op off shows only you with health, food, position and items", () -> {
            reset();
            c.runOnClient(mc -> Settings.coopEnabled = false);
            Checks.expect(c.computeOnClient(mc -> TeamPanelInit.panel() != null), "the team panel did not load");
            openTool("☻ Team", "TeamScreen");
            c.waitTicks(25);
            TeamStatus me = c.computeOnClient(mc -> TeamPanelInit.panel().self());
            Checks.expect(me != null, "no status for this window");
            String name = c.computeOnClient(mc -> mc.getUser().getName());
            Checks.expect(me.player().equals(name), "name " + me.player() + " (want " + name + ")");
            Checks.expect(me.health() > 0 && me.maxHealth() > 0, "health " + me.health() + "/" + me.maxHealth());
            Checks.expect(me.food() > 0, "food " + me.food());
            BlockPos at = c.computeOnClient(mc -> mc.player.blockPosition());
            Checks.expect(me.x() == at.getX() && me.y() == at.getY() && me.z() == at.getZ(),
                    "position " + me.x() + " " + me.y() + " " + me.z() + " (player at " + at.toShortString() + ")");
            Checks.expect(me.items().containsKey("minecraft:stone"), "items " + me.items());
            Checks.expect(c.computeOnClient(mc -> TeamPanelInit.panel().others().isEmpty()), "others shown with co-op off");
        });

        Checks.check("TM2", "Team: ⚙ Co-op settings opens Settings on the Online tab, Done comes back to Team", () -> {
            Checks.expect(Kit.screenName(c).equals("TeamScreen"), "not on Team: " + Kit.screenName(c));
            Kit.click(c, "⚙ Co-op settings");
            Checks.expect(Kit.screenName(c).equals("SettingsScreen"), "opened " + Kit.screenName(c));
            int tab = c.computeOnClient(mc -> {
                try {
                    var f = dev.buildingmod.macro.ui.SettingsScreen.class.getDeclaredField("tab");
                    f.setAccessible(true);
                    return f.getInt(mc.gui.screen());
                } catch (ReflectiveOperationException e) {
                    return -1;
                }
            });
            Checks.expect(tab == 5, "opened on tab " + tab + " (Online = 5)");
            Kit.click(c, "✔ Done");
            Checks.expect(Kit.screenName(c).equals("TeamScreen"), "Done went to " + Kit.screenName(c));
            Kit.closeScreen(c);
        });

        Checks.check("TM6", "Team: a paused build shows ⏸ \"Paused (…)\", a stopped one ■ \"Stopped: …\"", () -> {
            reset();
            MacroProgram p = row("tm6");
            c.runOnClient(mc -> {
                Services.executor.start(mc, p);
                Services.executor.pause();
            });
            boolean paused = Kit.waitUntil(c, 40, () -> {
                TeamStatus s = TeamPanelInit.panel().self();
                return s != null && s.state() == TeamStatus.State.PAUSED;
            });
            TeamStatus s1 = c.computeOnClient(mc -> TeamPanelInit.panel().self());
            Checks.expect(paused, "state " + s1.state() + " \"" + s1.activity() + "\"");
            Checks.expect(s1.activity().startsWith("Paused (Building \"tm6\""), "activity \"" + s1.activity() + "\"");
            Kit.combo(c, InputConstants.KEY_X);
            boolean stopped = Kit.waitUntil(c, 40, () -> TeamPanelInit.panel().self().state() == TeamStatus.State.STOPPED);
            TeamStatus s2 = c.computeOnClient(mc -> TeamPanelInit.panel().self());
            Checks.expect(stopped, "after P+X: " + s2.state() + " \"" + s2.activity() + "\"");
            Checks.expect(s2.activity().equals("Stopped: Stopped by you"), "activity \"" + s2.activity() + "\"");
        });
    }

    // ---- helpers ---------------------------------------------------------------------------------------

    private static void reset() {
        c.runOnClient(mc -> {
            if (Services.executor.isRunning()) Services.executor.stop(mc, "test reset");
        });
        Kit.closeScreen(c);
        clearArea();
        Kit.cmd(server, "gamemode creative @a");
        goHome();
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        c.waitTicks(5);
    }

    /** Three stone in a row in front of the player (x -1..1, z 2). */
    private static MacroProgram row(String name) {
        List<MacroAction> acts = new ArrayList<>();
        for (int x = -1; x <= 1; x++) acts.add(Progs.place(x, 0, 2, "minecraft:stone"));
        return Progs.at(name, FEET, acts);
    }

    private static void run(MacroProgram p, int timeout) {
        c.runOnClient(mc -> Services.executor.start(mc, p));
        boolean done = Kit.waitUntil(c, timeout, () -> !Kit.running());
        if (!done) {
            c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
            throw new AssertionError("still running after " + timeout + " ticks");
        }
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; messages: " + Kit.messages(c));
    }

    /** Pauses the executor right after it placed n blocks (once). */
    private static RunListener pauseAfterBlocks(int n) {
        AtomicInteger count = new AtomicInteger();
        return new RunListener() {
            @Override
            public void blockPlaced(Minecraft mc, BlockPos pos, String blockId) {
                if (count.incrementAndGet() == n) Services.executor.pause();
            }
        };
    }

    /** Waits real time (the stats count wall-clock time, test ticks may run faster than 20 a second). */
    private static void waitMs(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) c.waitTick();
    }

    private static BuildStats newest() {
        return c.computeOnClient(mc -> StatsInit.store().all().isEmpty() ? null : StatsInit.store().all().get(0));
    }

    private static List<String> names() {
        return c.computeOnClient(mc -> StatsInit.store().all().stream().map(b -> b.name + ":" + b.result).toList());
    }

    /** P → Tools tab → the tool button. */
    private static void openTool(String button, String screen) {
        Kit.closeScreen(c);
        Kit.key(c, InputConstants.KEY_P);
        Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SettingsScreen")), "P did not open settings");
        if (!Kit.hasButton(c, button)) Kit.click(c, "★ Tools");
        Kit.click(c, button);
        Checks.expect(Kit.screenName(c).equals(screen), button + " opened " + Kit.screenName(c));
    }

    private static void openStats() {
        openTool("≡ Build stats", "StatsScreen");
    }

    private static boolean deleteAllActive() {
        for (var w : Kit.widgets(Minecraft.getInstance().gui.screen())) {
            if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().startsWith("✖ Delete all")) return b.active;
        }
        return false;
    }
}
