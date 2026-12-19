package dev.buildingmod.macro.stats;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.api.v4.BuildReport;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.config.ItemSources;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * X6: listens to the executor and counts the current build: blocks placed/broken, building time
 * (pauses counted apart), money spent on /shop (the growth of ItemSources.spent() while building)
 * and the end-of-build check. Saves every 15 s while running, so a crash keeps the numbers.
 */
public final class StatsRecorder implements RunListener {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/stats");
    /** A tick gap longer than this (game frozen, world loading) counts only this much. */
    private static final long MAX_GAP_MS = 1_000;
    private static final long SAVE_EVERY_MS = 15_000;
    /** "Continue build" adds to the old entry if it started less than this long ago. */
    private static final long RESUME_MAX_AGE_MS = 7L * 24 * 3600 * 1000;

    private final StatsStore store;
    private volatile BuildStats current;
    private long lastTick;
    private long lastSave;
    private double lastSpent;
    /** Between a clearing() event and the first placed block, broken blocks count as "cleared". */
    private boolean clearingPhase;

    public StatsRecorder(StatsStore store) {
        this.store = store;
    }

    /** The build running now, or null. Read-only for screens. */
    public BuildStats current() {
        return current;
    }

    @Override
    public void started(Minecraft mc, MacroProgram program, BuildRun run, Start how) {
        long now = System.currentTimeMillis();
        String name = program == null ? "" : program.name();
        if (how == Start.FIX_PASS && current != null) return; // same build, keep counting
        BuildStats s = null;
        if (how == Start.RESUMED) {
            s = store.resumable(name == null || name.isBlank() ? "(no name)" : name, now, RESUME_MAX_AGE_MS);
            if (s != null) {
                s.resumes++;
                s.result = BuildStats.Result.RUNNING;
                s.reason = "";
                s.endedAt = 0;
            }
        }
        if (s == null) s = BuildStats.start(name, now);
        current = s;
        clearingPhase = false;
        lastTick = now;
        lastSave = now;
        lastSpent = ItemSources.spent();
        store.upsert(s);
        save();
    }

    @Override
    public void blockPlaced(Minecraft mc, BlockPos pos, String blockId) {
        BuildStats s = current;
        if (s == null) return;
        clearingPhase = false;
        s.addPlaced(blockId);
    }

    @Override
    public void blockBroken(Minecraft mc, BlockPos pos, String blockId) {
        BuildStats s = current;
        if (s != null) s.addBroken(clearingPhase);
    }

    @Override
    public void clearing(Minecraft mc, int plannedBreaks, int pass) {
        clearingPhase = true;
    }

    @Override
    public void stopped(Minecraft mc, String reason) {
        end(mc, BuildStats.Result.STOPPED, reason, null);
    }

    @Override
    public void finished(Minecraft mc, BuildReport report) {
        end(mc, BuildStats.Result.FINISHED, "", report);
    }

    private void end(Minecraft mc, BuildStats.Result result, String reason, BuildReport report) {
        BuildStats s = current;
        if (s == null) return;
        sample(System.currentTimeMillis(), false);
        current = null;
        s.result = result;
        s.reason = reason == null ? "" : reason;
        s.endedAt = System.currentTimeMillis();
        if (report != null) {
            s.checked = report.checked();
            s.wrong = report.wrong();
            s.fixed = report.fixed();
            s.stillWrong = report.stillWrong();
        }
        if (s.isTrivial() && s.resumes == 0) {
            store.remove(s); // a start that was stopped at once: not worth a line in the list
        } else if (mc != null && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(StatsFormat.chatSummary(s)));
        }
        save();
    }

    /** Every client tick: count time and money. */
    public void tick(Minecraft mc) {
        if (current == null) return;
        Executor ex = Services.executor;
        // The executor also waits while the singleplayer pause menu is open (the world is frozen):
        // that is paused time, not building time.
        boolean paused = (ex != null && ex.isPaused()) || (mc != null && mc.isPaused());
        long now = System.currentTimeMillis();
        sample(now, paused);
        if (now - lastSave >= SAVE_EVERY_MS) {
            lastSave = now;
            save();
        }
    }

    private void sample(long now, boolean paused) {
        BuildStats s = current;
        if (s == null) return;
        s.addTime(now - lastTick, paused, MAX_GAP_MS);
        lastTick = now;
        double spent = ItemSources.spent();
        if (spent > lastSpent) s.moneySpent += spent - lastSpent;
        lastSpent = spent; // also follows a reset of the total (it only goes down then)
    }

    /** The game is closing: keep the numbers counted since the last 15 s save (shown as "game closed" next start). */
    public void gameClosing() {
        if (current == null) return;
        sample(System.currentTimeMillis(), false);
        save();
    }

    void save() {
        try {
            store.save();
        } catch (Exception e) {
            LOG.warn("Could not save build stats: {}", e.getMessage());
        }
    }
}
