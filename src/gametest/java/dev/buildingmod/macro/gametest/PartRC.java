package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.check.CheckLogic;
import dev.buildingmod.macro.check.CheckScreen;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.resume.ResumeScreen;
import dev.buildingmod.macro.resume.ResumeState;
import dev.buildingmod.macro.resume.ResumeStore;
import dev.buildingmod.macro.resume.ResumeTracker;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TEST_GUIDE v4 parts (R and C) "Continue after a crash" (R1-R11) and "Check the build at the end and fix it"
 * (C1-C7; ids "v4-C…" because part C of the guide uses C1-C11 too). A small creative build of 16 blocks
 * (a grass block with stone on it, stone, and one stair) is built by the real executor with P+S.
 * Killing the game can't be done here: R1 checks the position saved while it runs, then stops it like a
 * disconnect and makes the tracker think the player joined again.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartRC extends TestWorld {
    private static final BlockPos O = new BlockPos(4, Y, 4);
    private static final String STAIRS = "minecraft:oak_stairs[facing=east,half=bottom]";
    /** rel -> wanted block, in build order. */
    private static final Map<BlockPos, String> WANT = new LinkedHashMap<>();

    static {
        WANT.put(new BlockPos(0, 0, 0), "minecraft:grass_block");
        WANT.put(new BlockPos(0, 1, 0), "minecraft:stone");
        WANT.put(new BlockPos(1, 0, 0), "minecraft:stone");
        WANT.put(new BlockPos(2, 0, 0), "minecraft:stone");
        WANT.put(new BlockPos(0, 0, 1), "minecraft:stone");
        WANT.put(new BlockPos(1, 0, 1), "minecraft:stone");
        WANT.put(new BlockPos(2, 0, 1), "minecraft:stone");
        WANT.put(new BlockPos(0, 0, 2), "minecraft:stone");
        WANT.put(new BlockPos(1, 0, 2), "minecraft:stone");
        WANT.put(new BlockPos(2, 0, 2), STAIRS);
        // two more rows: the blocks broken in C2/C6 must be older than the executor's own re-check of
        // the last few placements (it puts a block the server took back again by itself)
        for (int z = 3; z <= 4; z++) for (int x = 0; x <= 2; x++) WANT.put(new BlockPos(x, 0, z), "minecraft:stone");
    }

    /** "16": how many blocks the build has, for the check messages. */
    private static final String N = String.valueOf(WANT.size());

    private static final BlockPos GRASS = O;
    private static final BlockPos STAIR_AT = O.offset(2, 0, 2);
    private static final BlockPos MID = O.offset(0, 0, 1);

    private MacroProgram build;

    @Override
    void run() {
        build = program();
        boolean offer = Settings.offerResume, check = Settings.checkBuildAtEnd, fix = Settings.autoFixBuild,
                clear = Settings.clearAreaFirst;
        try {
            Settings.offerResume = true;
            Settings.checkBuildAtEnd = true;
            Settings.autoFixBuild = true;
            Settings.clearAreaFirst = false;
            prepare();
            checkPart();
            resumePart();
        } finally {
            Settings.offerResume = offer;
            Settings.checkBuildAtEnd = check;
            Settings.autoFixBuild = fix;
            Settings.clearAreaFirst = clear;
            if (Kit.running()) Kit.combo(c, InputConstants.KEY_X);
            c.runOnClient(mc -> {
                ResumeStore st = ResumeTracker.INSTANCE.store();
                if (st != null) st.clear();
            });
            Kit.closeScreen(c);
        }
    }

    // ---- C: check at the end and fix -----------------------------------------------------------

    private void checkPart() {
        Checks.check("v4-C1", "a build ends with \"Build check: all N blocks are right\"", () -> {
            clearArea();
            goHome();
            startBuild();
            Checks.expect(waitDone(), "the build did not finish in 2 minutes");
            Checks.expect(Kit.told(c, "build check", "all " + N + " blocks are right"), "no check message; messages: " + Kit.messages(c));
            String bad = wrongBlocks();
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad);
        });
        Checks.check("R6", "a build that finished is not offered again", () -> {
            Checks.expect(Kit.waitUntil(c, 20, () -> !store().exists()), "the save is still there after the build finished");
        });
        Checks.check("v4-C2", "blocks broken while it builds are fixed at the end", () -> {
            clearArea();
            goHome();
            startBuild();
            List<BlockPos> gone = breakTwoPlaced();
            Checks.expect(gone.size() == 2, "could not break 2 placed blocks while it built (broke " + gone + ")");
            Checks.expect(waitDone(), "the build did not finish in 2 minutes");
            Checks.expect(Kit.told(c, "build check", "wrong or missing", "fixing them now"), "no \"Fixing them now\"; messages: " + Kit.messages(c));
            Checks.expect(Kit.told(c, "all " + N + " blocks are right", "2 fixed"), "no \"all N blocks are right (2 fixed)\"; messages: " + Kit.messages(c));
            String bad = wrongBlocks();
            Checks.expect(bad.isEmpty(), "wrong blocks after the fix: " + bad);
        });
        Checks.check("v4-C3", "Check my build finds a turned stair; Fix them turns it (also with Clear the area on)", () -> {
            // the build is right after C2: turn the stair and take one stone away
            Kit.cmd(server, "setblock " + STAIR_AT.getX() + " " + STAIR_AT.getY() + " " + STAIR_AT.getZ()
                    + " minecraft:oak_stairs[facing=west,half=bottom]");
            Kit.cmd(server, "setblock " + MID.getX() + " " + MID.getY() + " " + MID.getZ() + " minecraft:air");
            c.waitTicks(5);
            c.runOnClient(mc -> Services.selected = build);
            c.setScreen(() -> new CheckScreen(null));
            Kit.click(c, "✔ Check now");
            List<CheckLogic.Wrong> wrong = listed();
            c.takeScreenshot("feature-v4-c3-check");
            Checks.expect(wrong.size() == 2, "listed " + wrong.size() + " wrong blocks, wanted 2: " + wrong);
            Checks.expect(wrong.stream().anyMatch(CheckLogic.Wrong::turned), "the stair is not listed as turned wrong: " + wrong);
            // Clear the area first must never break the right blocks around the ones to fix.
            Settings.clearAreaFirst = true;
            try {
                Kit.clearMessages(c);
                int started = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).programsStarted());
                Kit.click(c, "⚒ Fix them");
                Checks.expect(c.computeOnClient(mc -> ((ActionExecutor) Services.executor).programsStarted()) > started,
                        "Fix them did not start anything; message: " + message());
                Checks.expect(waitDone(), "the fix did not finish in 2 minutes");
            } finally {
                Settings.clearAreaFirst = false;
            }
            String bad = wrongBlocks();
            Checks.expect(bad.isEmpty(), "wrong blocks after Fix them: " + bad + "; messages: " + Kit.messages(c));
        });
        Checks.check("v4-C4", "Check my build on a right build: all right, empty list", () -> {
            c.setScreen(() -> new CheckScreen(null));
            Kit.click(c, "✔ Check now");
            List<CheckLogic.Wrong> wrong = listed();
            String msg = message();
            Kit.closeScreen(c);
            Checks.expect(wrong.isEmpty(), "listed " + wrong);
            Checks.expect(msg.startsWith("All " + N + " blocks are right"), "message: " + msg);
        });
        Checks.check("v4-C7", "grass that turned into dirt under a block is not wrong", () -> {
            Kit.cmd(server, "setblock " + GRASS.getX() + " " + GRASS.getY() + " " + GRASS.getZ() + " minecraft:dirt");
            c.waitTicks(5);
            c.setScreen(() -> new CheckScreen(null));
            Kit.click(c, "✔ Check now");
            List<CheckLogic.Wrong> wrong = listed();
            Kit.closeScreen(c);
            Checks.expect(wrong.isEmpty(), "dirt counted as wrong: " + wrong);
        });
        Checks.check("v4-C6", "Fix wrong blocks OFF: only reports what is still wrong", () -> {
            Settings.autoFixBuild = false;
            try {
                clearArea();
                goHome();
                startBuild();
                List<BlockPos> gone = breakTwoPlaced();
                Checks.expect(!gone.isEmpty(), "could not break a placed block while it built");
                Checks.expect(waitDone(), "the build did not finish in 2 minutes");
                Checks.expect(Kit.told(c, "still wrong", "for example at"), "no \"still wrong, for example at\"; messages: " + Kit.messages(c));
                Checks.expect(!Kit.told(c, "fixing them now"), "it fixed although Fix wrong blocks is off");
                Checks.expect(Kit.block(server, gone.get(0)).equals("minecraft:air"), "the broken block came back");
            } finally {
                Settings.autoFixBuild = true;
            }
        });
        Checks.manual("v4-C5", "Check now 100+ blocks away says some are too far",
                "needs walking out of the render distance (the client still sees blocks 100 blocks away at the default distance)");
    }

    // ---- R: continue after a crash ---------------------------------------------------------------

    private void resumePart() {
        Checks.check("R10", "\"Offer to continue\" off: nothing is saved", () -> {
            Settings.offerResume = false;
            try {
                clearArea();
                goHome();
                startBuild();
                c.waitTicks(60);
                Checks.expect(!store().exists(), "a save was written with the setting off");
                Kit.combo(c, InputConstants.KEY_X);
            } finally {
                Settings.offerResume = true;
            }
        });
        Checks.check("R5", "a build stopped with P+X is not offered", () -> {
            clearArea();
            goHome();
            startBuild();
            Checks.expect(Kit.waitUntil(c, 60, () -> store().exists()), "nothing was saved while it built");
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(Kit.waitUntil(c, 20, () -> !store().exists()), "the save is still there after P+X");
        });
        Checks.check("R1", "an interrupted build is saved while it runs and offered on the next join", () -> {
            interruptedBuild();
            ResumeStore.Saved s = c.computeOnClient(mc -> store().load());
            Checks.expect(s != null, "nothing saved");
            Checks.expect(s.state().name().equals(build.name()), "saved name " + s.state().name());
            Checks.expect(s.state().progress() > 0, "saved at 0%");
            rejoin();
            Checks.expect(Kit.waitUntil(c, 120, () -> Kit.screenName(c).equals("ResumeScreen")),
                    "\"Your build was interrupted\" did not open; screen: " + Kit.screenName(c));
            c.takeScreenshot("feature-v4-r1-offer");
        });
        Checks.check("R3", "Not now: it asks again on the next join", () -> {
            Kit.click(c, "Not now");
            Checks.expect(Kit.screenName(c).isEmpty(), "screen still open: " + Kit.screenName(c));
            Checks.expect(store().exists(), "Not now deleted the save");
            rejoin();
            Checks.expect(Kit.waitUntil(c, 120, () -> Kit.screenName(c).equals("ResumeScreen")), "not asked again");
        });
        Checks.check("R2", "Continue carries on, skips what is there, nothing built twice", () -> {
            Kit.clearMessages(c);
            Kit.click(c, "▶ Continue");
            Checks.expect(Kit.screenName(c).isEmpty(), "screen still open: " + Kit.screenName(c) + "; buttons: " + Kit.labels(c));
            Checks.expect(Kit.told(c, "continuing", "from"), "no \"Continuing … from N%\"; messages: " + Kit.messages(c));
            Checks.expect(waitDone(), "the build did not finish in 2 minutes");
            Checks.expect(Kit.told(c, "all " + N + " blocks are right"), "end check not all right; messages: " + Kit.messages(c));
            String bad = wrongBlocks();
            Checks.expect(bad.isEmpty(), "wrong or extra blocks: " + bad);
        });
        Checks.check("R4", "Forget it (twice): not asked any more", () -> {
            interruptedBuild();
            rejoin();
            Checks.expect(Kit.waitUntil(c, 120, () -> Kit.screenName(c).equals("ResumeScreen")), "not offered");
            Kit.click(c, "✖ Forget it");
            Kit.click(c, "Sure?");
            Checks.expect(Kit.waitUntil(c, 20, () -> !store().exists()), "the save is still there");
            Kit.closeScreen(c);
            rejoin();
            c.waitTicks(100);
            Checks.expect(!Kit.screenName(c).equals("ResumeScreen"), "asked again after Forget it");
        });
        Checks.check("R7", "a build from another server is not offered here; Continue is grey", () -> {
            save(new ResumeState("play.example.net", build.name(), 0, 0, 3, 1, 0.3, false, false, false,
                    System.currentTimeMillis(), "Left the world"));
            rejoin();
            c.waitTicks(100);
            Checks.expect(!Kit.screenName(c).equals("ResumeScreen"), "offered in the wrong world");
            c.setScreen(() -> new ResumeScreen(null, null));
            Checks.expect(Kit.hasButton(c, "▶ Continue"), "no Continue button; buttons: " + Kit.labels(c));
            Checks.expect(!active("▶ Continue"), "Continue is not grey");
            c.takeScreenshot("feature-v4-r7-other-world");
            Kit.closeScreen(c);
            c.runOnClient(mc -> store().clear());
        });
        Checks.check("R11", "interrupted while fixing: Continue checks again and fixes", () -> {
            // R4 left half a build: pretend it crashed in the fix pass (also take one more block away)
            Kit.cmd(server, "setblock " + MID.getX() + " " + MID.getY() + " " + MID.getZ() + " minecraft:air");
            String here = c.computeOnClient(ResumeTracker::worldKey);
            save(new ResumeState(here, build.name(), 0, 1, 0, 1, 1.0, false, true, false, System.currentTimeMillis(), ""));
            rejoin();
            Checks.expect(Kit.waitUntil(c, 120, () -> Kit.screenName(c).equals("ResumeScreen")), "not offered");
            Kit.clearMessages(c);
            Kit.click(c, "▶ Continue");
            Checks.expect(waitDone(), "it did not finish in 2 minutes");
            Checks.expect(Kit.told(c, "build check", "fixing them now"), "it did not check again; messages: " + Kit.messages(c));
            Checks.expect(Kit.told(c, "all " + N + " blocks are right", "fixed)"), "no \"all 10 blocks are right (N fixed)\"; messages: " + Kit.messages(c));
            String bad = wrongBlocks();
            Checks.expect(bad.isEmpty(), "wrong blocks: " + bad);
        });
        Checks.manual("R8", "3 repetitions, interrupted in round 2", "rounds are unit-tested (ResumeStateTest); try it in game");
        Checks.manual("R9", "queue of 2, interrupt the first, Continue", "the queue is covered by H5/H6; the combination needs a hand test");
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private void prepare() {
        if (Kit.running()) Kit.combo(c, InputConstants.KEY_X);
        Kit.closeScreen(c);
        Kit.cmd(server, "gamemode creative @a");
        c.runOnClient(mc -> {
            while (!V3Services.queue.list().isEmpty()) V3Services.queue.remove(0);
            if (Services.executor instanceof ActionExecutor ae) ae.setLoop(false);
            ResumeStore st = ResumeTracker.INSTANCE.store();
            if (st != null) st.clear();
        });
    }

    private MacroProgram program() {
        List<MacroAction> actions = new ArrayList<>();
        int tick = 0;
        for (Map.Entry<BlockPos, String> e : WANT.entrySet()) {
            actions.add(new MacroAction.PlaceBlock(tick, e.getKey(), e.getValue(), Direction.UP));
            tick += 5;
        }
        Segment seg = new Segment(0, O, "", List.copyOf(actions));
        Recording raw = new Recording("ci_v4_build", System.currentTimeMillis(), List.of(), List.of(),
                O.getX(), O.getY(), O.getZ());
        return new MacroProgram("ci_v4_build", raw, List.of(seg), List.of(new Placement(O, Rotation.NONE)), 1);
    }

    private void startBuild() {
        Kit.clearMessages(c);
        c.runOnClient(mc -> {
            Services.selected = build;
            if (Services.executor instanceof ActionExecutor ae) ae.setLoop(false);
        });
        Kit.combo(c, InputConstants.KEY_S);
        Checks.expect(Kit.waitUntil(c, 40, Kit::running), "P+S did not start the build; messages: " + Kit.messages(c));
    }

    private static boolean waitDone() {
        return Kit.waitUntil(c, 20 * 120, () -> !Kit.running());
    }

    /** Waits until 12 blocks are placed, pauses, breaks 2 placed stone blocks (server side), goes on. */
    private List<BlockPos> breakTwoPlaced() {
        List<BlockPos> gone = new ArrayList<>();
        Kit.waitUntil(c, 20 * 60, () -> placed() >= 12 || !Kit.running());
        pause(true);
        for (Map.Entry<BlockPos, String> e : WANT.entrySet()) {
            if (gone.size() == 2) break;
            BlockPos w = O.offset(e.getKey());
            if (w.equals(GRASS) || w.equals(O.offset(0, 1, 0)) || !e.getValue().equals("minecraft:stone")) continue;
            if (!Kit.block(server, w).equals("minecraft:stone")) continue;
            Kit.cmd(server, "setblock " + w.getX() + " " + w.getY() + " " + w.getZ() + " minecraft:air");
            gone.add(w);
        }
        c.waitTicks(3);
        pause(false);
        return gone;
    }

    private int placed() {
        int n = 0;
        for (Map.Entry<BlockPos, String> e : WANT.entrySet()) {
            BlockPos w = O.offset(e.getKey());
            if (w.equals(GRASS)) continue; // a grass block is placed first (dirt later): count the rest
            if (Kit.block(server, w).equals(base(e.getValue()))) n++;
        }
        return n;
    }

    /** "" when every wanted block is right (grass may be dirt, the stair faces east) and nothing extra is in the box. */
    private String wrongBlocks() {
        StringBuilder bad = new StringBuilder();
        for (Map.Entry<BlockPos, String> e : WANT.entrySet()) {
            BlockPos w = O.offset(e.getKey());
            String got = Kit.block(server, w);
            String want = base(e.getValue());
            boolean ok = got.equals(want) || (want.equals("minecraft:grass_block") && got.equals("minecraft:dirt"));
            if (ok && w.equals(STAIR_AT)) {
                String state = server.computeOnServer(s -> s.overworld().getBlockState(STAIR_AT).toString());
                ok = state.contains("facing=east");
                got = state;
            }
            if (!ok) bad.append(w.toShortString()).append('=').append(got).append(" (want ").append(e.getValue()).append(") ");
        }
        // nothing placed twice or next to where it belongs (one block around the build, ground level and up)
        for (int x = -1; x <= 3; x++)
            for (int y = 0; y <= 2; y++)
                for (int z = -1; z <= 5; z++) {
                    BlockPos rel = new BlockPos(x, y, z);
                    if (WANT.containsKey(rel)) continue;
                    BlockPos w = O.offset(rel);
                    String got = Kit.block(server, w);
                    if (!got.equals("minecraft:air")) bad.append("extra ").append(w.toShortString()).append('=').append(got).append(' ');
                }
        return bad.toString();
    }

    private static String base(String id) {
        int i = id.indexOf('[');
        return i < 0 ? id : id.substring(0, i);
    }

    /** Starts the build, lets it save a position, then stops it like a disconnect does. */
    private void interruptedBuild() {
        clearArea();
        goHome();
        startBuild();
        Kit.waitUntil(c, 20 * 60, () -> placed() >= 3 || !Kit.running());
        Checks.expect(Kit.running(), "the build finished before it could be interrupted");
        pause(true); // hold it here until the tracker saved a position past the start (every 2 s)
        boolean saved = Kit.waitUntil(c, 100, () -> {
            ResumeStore.Saved s = store().load();
            return s != null && s.state().progress() > 0;
        });
        Checks.expect(saved, "no position past 0% was saved while it ran");
        c.runOnClient(mc -> Services.executor.stop(mc, "Left the world"));
        Checks.expect(Kit.waitUntil(c, 20, () -> store().exists()), "nothing saved after the stop");
        c.waitTicks(5);
    }

    private static void pause(boolean on) {
        c.runOnClient(mc -> {
            if (!(Services.executor instanceof ActionExecutor ae) || !ae.isRunning()) return;
            if (on) ae.pause();
            else ae.resume();
        });
    }

    private static ResumeStore store() {
        return ResumeTracker.INSTANCE.store();
    }

    private void save(ResumeState s) {
        c.runOnClient(mc -> {
            try {
                store().saveProgram(build);
                store().saveState(s);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** Makes the tracker act as if the player just joined (the offer comes about 3 seconds later). */
    private static void rejoin() {
        Kit.closeScreen(c);
        c.runOnClient(mc -> {
            try {
                Field offered = ResumeTracker.class.getDeclaredField("offeredThisJoin");
                offered.setAccessible(true);
                offered.setBoolean(ResumeTracker.INSTANCE, false);
                Field ticks = ResumeTracker.class.getDeclaredField("joinTicks");
                ticks.setAccessible(true);
                ticks.setInt(ResumeTracker.INSTANCE, 0);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static boolean active(String label) {
        return c.computeOnClient(mc -> {
            for (AbstractWidget w : Kit.widgets(mc.gui.screen())) {
                if (w instanceof Button b && b.visible && b.getMessage().getString().startsWith(label)) return b.active;
            }
            return false;
        });
    }

    /** The wrong blocks the open Check my build screen lists. */
    @SuppressWarnings("unchecked")
    private static List<CheckLogic.Wrong> listed() {
        return c.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            if (!(s instanceof CheckScreen)) throw new AssertionError("Check my build is not open: " + s);
            try {
                Field f = CheckScreen.class.getDeclaredField("wrong");
                f.setAccessible(true);
                return new ArrayList<>((List<CheckLogic.Wrong>) f.get(s));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The message line of the open Check my build screen. */
    private static String message() {
        return c.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            if (!(s instanceof CheckScreen)) return "(screen " + s + ")";
            try {
                Field f = CheckScreen.class.getDeclaredField("message");
                f.setAccessible(true);
                return String.valueOf(f.get(s));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
