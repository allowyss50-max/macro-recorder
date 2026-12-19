package dev.buildingmod.macro.resume;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.api.v4.BuildReport;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.reconnect.ReconnectEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * X2 continue after a crash. Listens to the executor: saves the program when a run starts and where it
 * is every couple of seconds while it runs (only when a step finished since the last save). Forgets the
 * save when the run finishes or you stop it yourself; keeps it for every other stop (disconnect, crash,
 * low health, an error). On the next join of the same server or world it offers to continue.
 * Files are written on a background thread, in order, so a big program never makes the game stutter.
 */
public final class ResumeTracker implements RunListener {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    /** Save at most every 2 seconds. */
    static final int SAVE_EVERY_TICKS = 40;
    /** Wait 3 seconds after joining before offering (chunks load, lobby/welcome screens first). */
    static final int OFFER_AFTER_TICKS = 60;

    public static final ResumeTracker INSTANCE = new ResumeTracker();

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "macrorecorder-resume");
        t.setDaemon(true);
        return t;
    });
    private ResumeStore store;

    /** The save of the run going on now; null = nothing is being saved. */
    private ResumeState current;
    private boolean dirty;
    private int ticksSinceWrite;
    private boolean offeredThisJoin;
    private int joinTicks;

    private ResumeTracker() {}

    void attach(ResumeStore store) {
        this.store = store;
    }

    public ResumeStore store() {
        return store;
    }

    // ---- executor events --------------------------------------------------------------------

    @Override
    public void started(Minecraft mc, MacroProgram program, BuildRun run, Start how) {
        if (store == null) return;
        if (how == Start.FIX_PASS) {
            // The fixes are part of the same build: on resume, check the build again and fix what is left.
            if (current != null) {
                current = current.withFixing(true, System.currentTimeMillis());
                writeState(current);
            }
            return;
        }
        if (!Settings.offerResume || coopActive() || program == null) {
            // Co-op claims live in the team, not in a file: a co-op run is not continued alone.
            current = null;
            io.execute(store::clear);
            return;
        }
        ActionExecutor ex = executor();
        int reps = ex == null ? Math.max(1, program.repetitions()) : ex.repetitions();
        boolean loop = ex != null && ex.isLoop();
        boolean clearing = ex != null && ex.isClearing();
        current = new ResumeState(worldKey(mc), program.name(), 0, 0, 0, reps, 0, clearing, false, loop,
                System.currentTimeMillis(), "");
        ResumeState first = current;
        io.execute(() -> {
            try {
                store.saveProgram(program);
                store.saveState(first);
            } catch (Exception e) {
                LOG.warn("Could not save the build for later", e);
            }
        });
        // startAt (resume) moves the position right after this event: save it on the next tick.
        dirty = how == Start.RESUMED;
        ticksSinceWrite = SAVE_EVERY_TICKS;
    }

    @Override
    public void stepDone(Minecraft mc, int repetition, int segment, int index, dev.buildingmod.macro.api.action.MacroAction action) {
        if (current != null) dirty = true;
    }

    @Override
    public void stopped(Minecraft mc, String reason) {
        if (current == null || store == null) return;
        if (ResumeState.stoppedOnPurpose(reason)) {
            current = null;
            io.execute(store::clear);
            return;
        }
        ResumeState last = snapshot(current).withReason(reason, System.currentTimeMillis());
        current = null;
        writeState(last);
        LOG.info("Saved '{}' at {} to continue later ({})", last.name(), last.percent(), reason);
    }

    @Override
    public void finished(Minecraft mc, BuildReport report) {
        if (current == null || store == null) return;
        current = null;
        io.execute(store::clear);
    }

    // ---- tick: throttled saves and the offer on join ----------------------------------------

    void onEndTick(Minecraft mc) {
        if (current != null && store != null) {
            ticksSinceWrite++;
            ActionExecutor ex = executor();
            if (dirty && ticksSinceWrite >= SAVE_EVERY_TICKS && ex != null && ex.isRunning()) {
                dirty = false;
                ticksSinceWrite = 0;
                current = snapshot(current);
                writeState(current);
            }
        }
        offerTick(mc);
    }

    private void offerTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            offeredThisJoin = false;
            joinTicks = 0;
            return;
        }
        if (offeredThisJoin || store == null) return;
        if (++joinTicks < OFFER_AFTER_TICKS) return;
        if (mc.gui.screen() != null || ReconnectEvents.isRecovering()) return; // ask when the screen is free
        offeredThisJoin = true;
        if (!Settings.offerResume || current != null) return;
        if (Services.executor != null && Services.executor.isRunning()) return; // auto-reconnect continued it
        if (!store.exists()) return;
        ResumeStore.Saved saved = store.load();
        if (saved == null || !saved.state().sameWorld(worldKey(mc))) return; // offered when you join that one
        mc.gui.setScreen(new ResumeScreen(null, saved));
    }

    // ---- continue / forget ------------------------------------------------------------------

    /** Starts the saved build where it stopped. Returns a message for the screen, "" when it started. */
    public static String continueBuild(Minecraft mc, ResumeStore.Saved saved) {
        if (mc.player == null) return "Join the world first.";
        if (Services.executor == null) return "The building part of the mod did not load (see logs/latest.log).";
        if (Services.executor.isRunning()) return "Something is already running. Stop it first (" + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.stop") + ").";
        ResumeState s = saved.state();
        MacroProgram program = saved.program();
        boolean loop = s.loop() || s.reps() == Integer.MAX_VALUE;
        if (!loop && s.reps() > 0) program = ProgramCodec.withRepetitions(program, s.reps());
        ActionExecutor ex = executor();
        if (ex != null) ex.setLoop(loop);
        if (s.fixing()) {
            // It was fixing wrong blocks: skip to the end, so the build is checked and fixed again.
            int lastRep = loop ? s.rep() : Math.max(0, s.reps() - 1);
            Services.executor.startAt(mc, program, lastRep, program.segments().size(), 0, false);
        } else {
            Services.executor.startAt(mc, program, s.rep(), s.segment(), s.index(), s.clearing());
        }
        if (!Services.executor.isRunning()) {
            String why = Services.executor.lastStopReason();
            return why == null || why.isEmpty() ? "It could not start." : why;
        }
        String msg = "§a[Macro] ▶ Continuing \"" + s.name() + "\" from "
                + s.percent() + ". Press " + dev.buildingmod.macro.ui.Ui.key("key.macrorecorder.stop") + " to stop.";
        dev.buildingmod.macro.ui.Notice.remember(msg); // the in-game tests read it there
        mc.player.sendSystemMessage(Component.literal(msg));
        return "";
    }

    public void forget() {
        if (store != null) io.execute(store::clear);
    }

    // ---- helpers ----------------------------------------------------------------------------

    private ResumeState snapshot(ResumeState base) {
        ActionExecutor ex = executor();
        if (ex == null || base.fixing()) return base;
        int[] p = ex.position();
        return base.at(p[0], p[1], p[2], ex.progress(), ex.isClearing(), System.currentTimeMillis());
    }

    private void writeState(ResumeState s) {
        io.execute(() -> {
            try {
                store.saveState(s);
            } catch (Exception e) {
                LOG.warn("Could not save the build position", e);
            }
        });
    }

    private static ActionExecutor executor() {
        return Services.executor instanceof ActionExecutor a ? a : null;
    }

    private static boolean coopActive() {
        try {
            return V3Services.coop != null && V3Services.coop.isActive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** "play.example.net" on a server, "singleplayer:My World" in singleplayer, "" if unknown. */
    public static String worldKey(Minecraft mc) {
        try {
            ServerData d = mc.getCurrentServer();
            if (d != null && d.ip != null) return d.ip.trim().toLowerCase(Locale.ROOT);
            if (mc.getSingleplayerServer() != null) {
                return "singleplayer:" + mc.getSingleplayerServer().getWorldData().getLevelName();
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("No world key", e);
        }
        return "";
    }

    /** "the server play.example.net" / "the world \"My World\"". */
    public static String worldText(String key) {
        if (key == null || key.isEmpty()) return "another world";
        if (key.startsWith("singleplayer:")) return "the world \"" + key.substring(13) + "\"";
        return "the server " + key;
    }
}
