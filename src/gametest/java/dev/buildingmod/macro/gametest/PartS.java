package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.capture.EventRecorder;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.sneak.SneakRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

/**
 * Sneak / shift during playback (Alex 2026-12-14: "shifting only partially works"). Part S of the
 * feature test: held shift with "Sneak: Toggle" and "Hold", letting go on stop, placing against a
 * chest or crafting table, sneaking where the recording sneaked, and the feet block over an edge.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartS extends TestWorld {
    private static final BlockPos ORIGIN = new BlockPos(0, Y, 0);

    @Override
    void run() {
        c.runOnClient(mc -> {
            MacroServices.playback.setLoop(false);
            ((ActionExecutor) Services.executor).setLoop(false);
        });
        PartF.closeContainer();
        c.runOnClient(mc -> { // standing, not flying: shift would fly down and edges need the ground
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
        });
        boolean toggleBefore = c.computeOnClient(mc -> mc.options.toggleCrouch().get());
        try {
            Checks.check("S1", "Sneak: Toggle – held shift replays steady (on 10, off 10, on 10 ticks)", () -> pattern(true));
            Checks.check("S2", "Sneak: Hold – held shift replays steady (on 10, off 10, on 10 ticks)", () -> pattern(false));
            Checks.check("S3", "stopping while the replay sneaks lets go of shift (Toggle on)", this::stopLetsGo);
            Checks.check("S4", "placing against a chest and a crafting table sneaks: block placed, nothing opens", this::placeAgainstUsable);
            Checks.check("S5", "a step recorded while sneaking is done sneaking, and shift is let go after", this::recordedSneak);
            Checks.check("S6", "placing on plain ground does not sneak", this::noNeedlessSneak);
            Checks.check("S7", "hanging over an edge, the recorded spot is the block that holds you up", this::edgeFeet);
            if (c.computeOnClient(mc -> mc.mouseHandler.isMouseGrabbed())) {
                Checks.check("S8", "raw replay (PlaybackEngine) with Toggle: steady shift, released after", this::rawEngine);
            } else {
                Checks.manual("S8", "raw replay (PlaybackEngine) with Toggle",
                        "the CI window has no mouse focus, so raw playback waits; S1-S3 test the same key code through the executor");
            }
        } finally {
            c.runOnClient(mc -> {
                mc.options.toggleCrouch().set(toggleBefore);
                dev.buildingmod.macro.playback.KeyDriver.hold(mc.options.keyShift, false);
            });
            clearArea();
            goHome();
            c.runOnClient(mc -> Services.selected = recorded);
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static void setToggle(boolean on) {
        c.runOnClient(mc -> {
            mc.options.toggleCrouch().set(on);
            dev.buildingmod.macro.playback.KeyDriver.hold(mc.options.keyShift, false);
        });
        c.waitTicks(3);
    }

    /** Frames that only press shift: true = held that tick. Camera and slot stay where they are. */
    private static Recording sneakFrames(String name, boolean... held) {
        float[] look = c.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot(),
                mc.player.getInventory().getSelectedSlot()});
        List<Frame> frames = new ArrayList<>();
        for (boolean h : held) frames.add(new Frame(look[0], look[1], (int) look[2], new boolean[]{h}, new int[]{0}));
        return new Recording(name, System.currentTimeMillis(), List.of(SneakRules.SNEAK_KEY), List.copyOf(frames), 0.5, Y, 0.5);
    }

    private static boolean[] runs(int... lengths) {
        int n = 0;
        for (int l : lengths) n += l;
        boolean[] out = new boolean[n];
        int i = 0;
        boolean on = false;
        for (int l : lengths) {
            for (int k = 0; k < l; k++) out[i++] = on;
            on = !on;
        }
        return out;
    }

    private static MacroProgram program(String name, Recording raw, List<MacroAction> actions) {
        Segment s = new Segment(0, ORIGIN, "", List.copyOf(actions));
        return new MacroProgram(name, raw, List.of(s), List.of(new Placement(ORIGIN, Rotation.NONE)), 1);
    }

    /** One observation per tick while it runs: [shift key down, player sneaking]. */
    private static List<boolean[]> runWatching(MacroProgram p, int seconds) {
        PartF.closeContainer();
        c.runOnClient(mc -> {
            ((ActionExecutor) Services.executor).setLoop(false);
            Services.selected = p;
            Services.executor.start(mc, p);
        });
        List<boolean[]> seen = new ArrayList<>();
        for (int i = 0; i < 20 * seconds && c.computeOnClient(mc -> Kit.running()); i++) {
            c.waitTick();
            seen.add(c.computeOnClient(mc -> new boolean[]{mc.options.keyShift.isDown(), mc.player.isShiftKeyDown()}));
        }
        boolean done = !c.computeOnClient(mc -> Kit.running());
        String doing = c.computeOnClient(mc -> ((ActionExecutor) Services.executor).activity());
        if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        Checks.expect(done, "still running after " + seconds + " s; doing: " + doing + "; messages: " + Kit.messages(c));
        Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
        c.waitTicks(3);
        return seen;
    }

    /** Lengths of the runs of equal values, e.g. FFTTTF -> [2,3,1], and the first value. */
    private static String rle(List<boolean[]> seen, int col) {
        StringBuilder sb = new StringBuilder();
        Boolean cur = null;
        int n = 0;
        for (boolean[] s : seen) {
            if (cur != null && s[col] == cur) {
                n++;
                continue;
            }
            if (cur != null) sb.append(cur ? "on" : "off").append(n).append(' ');
            cur = s[col];
            n = 1;
        }
        if (cur != null) sb.append(cur ? "on" : "off").append(n);
        return sb.toString().strip();
    }

    private static List<Integer> onRuns(List<boolean[]> seen, int col) {
        List<Integer> out = new ArrayList<>();
        int n = 0;
        for (boolean[] s : seen) {
            if (s[col]) n++;
            else if (n > 0) {
                out.add(n);
                n = 0;
            }
        }
        if (n > 0) out.add(n);
        return out;
    }

    private static void releasedAfter() {
        boolean[] after = c.computeOnClient(mc -> new boolean[]{mc.options.keyShift.isDown(), mc.player.isShiftKeyDown()});
        Checks.expect(!after[0] && !after[1], "still sneaking after the end (key down " + after[0] + ", player " + after[1] + ")");
    }

    // ---- checks --------------------------------------------------------------------------------

    /** Executor RAW path (the timeline mode replays recordings through it). */
    private void pattern(boolean toggle) {
        clearArea();
        goHome();
        setToggle(toggle);
        Recording rec = sneakFrames("sneak-pattern", runs(0, 10, 10, 10, 3));
        MacroProgram p = program("sneak-pattern", rec, List.of(new MacroAction.RawInput(0, rec.frames())));
        List<boolean[]> seen = runWatching(p, 15);
        List<Integer> keyRuns = onRuns(seen, 0);
        List<Integer> playerRuns = onRuns(seen, 1);
        String detail = " (toggle " + toggle + "; key " + rle(seen, 0) + "; player " + rle(seen, 1) + ")";
        Checks.expect(keyRuns.size() == 2, "shift went on " + keyRuns.size() + " times, expected 2" + detail);
        for (int r : keyRuns) Checks.expect(Math.abs(r - 10) <= 1, "shift held " + r + " ticks, expected 10" + detail);
        Checks.expect(playerRuns.size() == 2, "player crouched " + playerRuns.size() + " times, expected 2" + detail);
        for (int r : playerRuns) Checks.expect(r >= 8, "player crouched only " + r + " ticks in a row" + detail);
        releasedAfter();
    }

    private void stopLetsGo() {
        clearArea();
        goHome();
        setToggle(true);
        Recording rec = sneakFrames("sneak-stop", runs(0, 100));
        MacroProgram p = program("sneak-stop", rec, List.of(new MacroAction.RawInput(0, rec.frames())));
        c.runOnClient(mc -> {
            Services.selected = p;
            Services.executor.start(mc, p);
        });
        boolean sneaking = Kit.waitUntil(c, 40, () -> c.computeOnClient(mc -> mc.player.isShiftKeyDown()));
        Checks.expect(sneaking, "never sneaked");
        c.waitTicks(10);
        c.runOnClient(mc -> Services.executor.stop(mc, "test"));
        c.waitTicks(3);
        releasedAfter();
        c.waitTicks(10);
        releasedAfter(); // and it stays let go (a toggle key would flip back on a stray setDown(true))
    }

    private void placeAgainstUsable() {
        clearArea();
        goHome();
        setToggle(false);
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        BlockPos chest = new BlockPos(4, Y, 3);
        BlockPos table = new BlockPos(-3, Y, 3);
        Kit.cmd(server, "setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
        Kit.cmd(server, "setblock " + table.getX() + " " + table.getY() + " " + table.getZ() + " minecraft:crafting_table");
        c.waitTicks(5);
        MacroProgram p = program("sneak-place", null, List.of(
                new MacroAction.PlaceBlock(0, chest.above().subtract(ORIGIN), "minecraft:stone", Direction.UP),
                new MacroAction.PlaceBlock(0, table.above().subtract(ORIGIN), "minecraft:stone", Direction.UP)));
        List<String> screens = new ArrayList<>();
        PartF.closeContainer();
        c.runOnClient(mc -> {
            Services.selected = p;
            Services.executor.start(mc, p);
        });
        boolean crouched = false;
        for (int i = 0; i < 20 * 30 && c.computeOnClient(mc -> Kit.running()); i++) {
            c.waitTick();
            String s = Kit.screenName(c);
            if (!s.isEmpty() && !screens.contains(s)) screens.add(s);
            crouched |= c.computeOnClient(mc -> mc.player.isShiftKeyDown());
        }
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        if (c.computeOnClient(mc -> Kit.running())) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
        c.waitTicks(3);
        String onChest = Kit.block(server, chest.above());
        String onTable = Kit.block(server, table.above());
        PartF.closeContainer();
        Checks.expect(screens.isEmpty(), "opened " + screens + " instead of placing (stone on chest: " + onChest + ", on table: " + onTable + ")");
        Checks.expect(onChest.equals("minecraft:stone"), "on the chest: " + onChest + "; stop reason: " + why);
        Checks.expect(onTable.equals("minecraft:stone"), "on the crafting table: " + onTable + "; stop reason: " + why);
        Checks.expect(Kit.block(server, chest).equals("minecraft:chest"), "the chest is gone: " + Kit.block(server, chest));
        Checks.expect(crouched, "placed without sneaking (the server must have refused to open them by luck)");
        releasedAfter();
    }

    private void recordedSneak() {
        clearArea();
        goHome();
        setToggle(true); // the harder case
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        // Recording: shift held from tick 5 to 40; the block was placed at tick 20.
        Recording rec = sneakFrames("sneak-recorded", runs(5, 36, 4));
        BlockPos ground = new BlockPos(2, Y, 3);
        MacroProgram p = program("sneak-recorded", rec, List.of(
                new MacroAction.PlaceBlock(20, ground.subtract(ORIGIN), "minecraft:stone", Direction.UP)));
        List<boolean[]> seen = runWatching(p, 20);
        Checks.expect(Kit.block(server, ground).equals("minecraft:stone"), "not placed: " + Kit.block(server, ground));
        Checks.expect(!onRuns(seen, 1).isEmpty(), "never sneaked while placing (key " + rle(seen, 0) + "; player " + rle(seen, 1) + ")");
        Checks.expect(onRuns(seen, 0).size() == 1, "shift flickered: " + rle(seen, 0));
        releasedAfter();
    }

    private void noNeedlessSneak() {
        clearArea();
        goHome();
        setToggle(false);
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        BlockPos ground = new BlockPos(-2, Y, 3);
        MacroProgram p = program("no-sneak", null, List.of(
                new MacroAction.PlaceBlock(0, ground.subtract(ORIGIN), "minecraft:stone", Direction.UP)));
        List<boolean[]> seen = runWatching(p, 20);
        Checks.expect(Kit.block(server, ground).equals("minecraft:stone"), "not placed: " + Kit.block(server, ground));
        Checks.expect(onRuns(seen, 0).isEmpty(), "sneaked for no reason: " + rle(seen, 0));
    }

    private void edgeFeet() {
        clearArea();
        BlockPos pillar = new BlockPos(10, Y + 3, 10);
        Kit.cmd(server, "setblock " + pillar.getX() + " " + pillar.getY() + " " + pillar.getZ() + " minecraft:stone");
        // Centre at x=11.2 (above air), box 10.9..11.5 still on the pillar block at x=10.
        Kit.cmd(server, "tp @a 11.2 " + (Y + 4) + " 10.5 0 0");
        c.waitTicks(10);
        double[] at = c.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.onGround() ? 1 : 0});
        Checks.expect(at[3] == 1 && Math.abs(at[1] - (Y + 4)) < 0.01, "not standing on the edge: " + at[0] + " " + at[1] + " " + at[2] + " onGround " + at[3]);
        BlockPos plain = c.computeOnClient(mc -> mc.player.blockPosition());
        BlockPos feet = c.computeOnClient(mc -> EventRecorder.standingFeet(mc.level, mc.player));
        Checks.expect(plain.equals(new BlockPos(11, Y + 4, 10)), "test set-up: feet block " + plain.toShortString());
        Checks.expect(feet.equals(pillar.above()), "recorded spot " + feet.toShortString() + ", expected " + pillar.above().toShortString());
        goHome();
        BlockPos home = c.computeOnClient(mc -> EventRecorder.standingFeet(mc.level, mc.player));
        Checks.expect(home.equals(new BlockPos(0, Y, 0)), "on flat ground: " + home.toShortString());
    }

    private void rawEngine() {
        clearArea();
        goHome();
        setToggle(true);
        Recording rec = sneakFrames("sneak-raw", runs(0, 10, 10, 10, 3));
        c.runOnClient(mc -> MacroServices.playback.start(mc, rec, false));
        List<boolean[]> seen = new ArrayList<>();
        for (int i = 0; i < 60 && c.computeOnClient(mc -> MacroServices.playback.isPlaying()); i++) {
            c.waitTick();
            seen.add(c.computeOnClient(mc -> new boolean[]{mc.options.keyShift.isDown(), mc.player.isShiftKeyDown()}));
        }
        c.runOnClient(mc -> MacroServices.playback.stop(mc));
        c.waitTicks(3);
        List<Integer> keyRuns = onRuns(seen, 0);
        Checks.expect(keyRuns.size() == 2, "shift went on " + keyRuns.size() + " times, expected 2 (key " + rle(seen, 0) + ")");
        for (int r : keyRuns) Checks.expect(Math.abs(r - 10) <= 1, "shift held " + r + " ticks (key " + rle(seen, 0) + ")");
        releasedAfter();
    }
}
