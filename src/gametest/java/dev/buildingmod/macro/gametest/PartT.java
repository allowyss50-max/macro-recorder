package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.drill.SpecialTool;
import dev.buildingmod.macro.drill.SpecialTools;
import dev.buildingmod.macro.exec.ActionExecutor;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * T9 "Place and break blocks on time": blocks are placed and broken without wasted ticks (semantic
 * executor), held breaking in survival runs straight through, drills/instamine tools still work, and in
 * timeline mode every click lands on the recorded block even when the player stands a bit off.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartT extends TestWorld {
    private static final BlockPos FEET = new BlockPos(0, Y, 0);

    @Override
    void run() {
        boolean clearFirst = Settings.clearAreaFirst;
        Settings.clearAreaFirst = false;
        try {
            semantic();
            timeline();
        } finally {
            Settings.clearAreaFirst = clearFirst;
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        }
    }

    private void semantic() {
        Checks.check("T1", "executor places a row of 5 blocks, one per tick (no aiming or checking ticks)", () -> {
            reset();
            List<MacroAction> acts = new ArrayList<>();
            for (int x = -2; x <= 2; x++) acts.add(Progs.place(x, 0, 2, "minecraft:stone"));
            long ticks = run(Progs.at("t1", FEET, acts), 20 * 10);
            String bad = row("minecraft:stone", -2, 2, 2);
            Checks.expect(bad.isEmpty(), "not placed: " + bad + "; messages: " + Kit.messages(c));
            Checks.expect(ticks <= 12, "took " + ticks + " ticks for 5 blocks (was 16 before: aim tick + check tick each)");
        });
        Checks.check("T2", "creative: breaks a row of 5 blocks, one per tick", () -> {
            reset();
            Kit.cmd(server, "fill -2 " + Y + " 2 2 " + Y + " 2 minecraft:stone");
            c.waitTicks(3);
            List<MacroAction> acts = new ArrayList<>();
            for (int x = -2; x <= 2; x++) acts.add(Progs.breakAt(x, 0, 2, "minecraft:stone"));
            long ticks = run(Progs.at("t2", FEET, acts), 20 * 10);
            String bad = row("minecraft:air", -2, 2, 2);
            Checks.expect(bad.isEmpty(), "not broken: " + bad + "; messages: " + Kit.messages(c));
            Checks.expect(ticks <= 12, "took " + ticks + " ticks for 5 blocks");
        });
        Checks.check("T3", "survival: holding the pickaxe mines 3 stone straight through", () -> {
            reset();
            Kit.cmd(server, "gamemode survival @a");
            Kit.cmd(server, "effect clear @a");
            Kit.cmd(server, "item replace entity @a hotbar.2 with minecraft:diamond_pickaxe");
            Kit.cmd(server, "fill -1 " + Y + " 2 1 " + Y + " 2 minecraft:stone");
            c.waitTicks(3);
            List<MacroAction> acts = new ArrayList<>();
            for (int x = -1; x <= 1; x++) acts.add(Progs.breakAt(x, 0, 2, "minecraft:stone"));
            MacroProgram prog = Progs.at("t3", FEET, acts);
            c.runOnClient(mc -> Services.executor.start(mc, prog));
            // Run tick at which each stone is gone on the client: the gaps show any pause between blocks.
            long[] goneAt = {-1, -1, -1};
            for (int i = 0; i < 20 * 20 && c.computeOnClient(mc -> Kit.running()); i++) {
                long[] now = c.computeOnClient(mc -> {
                    long[] r = new long[4];
                    r[3] = ((ActionExecutor) Services.executor).elapsedTicks();
                    for (int k = 0; k < 3; k++) r[k] = mc.level.getBlockState(new BlockPos(k - 1, Y, 2)).isAir() ? 1 : 0;
                    return r;
                });
                for (int k = 0; k < 3; k++) if (goneAt[k] < 0 && now[k] == 1) goneAt[k] = now[3];
                c.waitTick();
            }
            String times = "gone at run ticks " + goneAt[0] + ", " + goneAt[1] + ", " + goneAt[2];
            String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
            Checks.expect(!c.computeOnClient(mc -> Kit.running()), "still running after 20 s; " + times);
            Checks.expect(why == null || why.isEmpty(), "stopped: " + why + "; " + times);
            String bad = row("minecraft:air", -1, 1, 2);
            Checks.expect(bad.isEmpty(), "not broken: " + bad + "; " + times + "; messages: " + Kit.messages(c));
            // Diamond pickaxe on stone: 1 start tick + 6 ticks of digging per block; between blocks vanilla waits
            // 5 ticks like a held mouse. No other pause is allowed: each next block within 7 + 5 + 2 ticks.
            Checks.expect(goneAt[0] > 0 && goneAt[0] <= 7 + 6, "first stone took " + goneAt[0] + " ticks; " + times);
            Checks.expect(goneAt[1] - goneAt[0] <= 7 + 5 + 2 && goneAt[2] - goneAt[1] <= 7 + 5 + 2,
                    "pause between blocks; " + times);
            Kit.cmd(server, "gamemode creative @a");
            Kit.cmd(server, "kill @e[type=item]");
        });
        Checks.check("T4", "instamine and 3x3x3 drill rules still break every block", () -> {
            reset();
            List<SpecialTool> before = c.computeOnClient(mc -> List.copyOf(SpecialTools.all()));
            try {
                c.runOnClient(mc -> {
                    SpecialTools.add(new SpecialTool("minecraft:golden_pickaxe", "", 1, true));
                    SpecialTools.add(new SpecialTool("minecraft:netherite_pickaxe", "", 3, true));
                });
                for (String tool : new String[]{"golden_pickaxe", "netherite_pickaxe"}) {
                    Kit.cmd(server, "item replace entity @a hotbar.3 with minecraft:" + tool);
                    Kit.cmd(server, "fill -2 " + Y + " 2 2 " + Y + " 2 minecraft:stone");
                    c.waitTicks(3);
                    List<MacroAction> acts = new ArrayList<>();
                    for (int x = -2; x <= 2; x++) acts.add(Progs.breakAt(x, 0, 2, "minecraft:stone"));
                    // A drill makes the next blocks wait up to 10 ticks for the server's cube (vanilla only breaks one).
                    long ticks = run(Progs.at("t4-" + tool, FEET, acts), 20 * 15);
                    String bad = row("minecraft:air", -2, 2, 2);
                    Checks.expect(bad.isEmpty(), tool + ": not broken: " + bad + "; messages: " + Kit.messages(c));
                    Checks.expect(ticks <= 5 * 12 + 10, tool + ": took " + ticks + " ticks");
                }
            } finally {
                c.runOnClient(mc -> {
                    while (!SpecialTools.all().isEmpty()) SpecialTools.remove(0);
                    for (SpecialTool t : before) SpecialTools.add(t);
                });
                Kit.cmd(server, "clear @a minecraft:golden_pickaxe");
                Kit.cmd(server, "clear @a minecraft:netherite_pickaxe");
            }
        });
    }

    private void timeline() {
        Checks.check("T5", "timeline: clicks land on the recorded blocks when standing 0.4 blocks off", () -> {
            reset();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "not recording");
            c.waitTicks(3);
            // Aim near the +x edge of each top face: from 0.4 blocks further +x, the same camera would hit the next block.
            for (int x = -1; x <= 1; x++) {
                aimAt(x + 0.85, Y, 3.5);
                c.waitTicks(2);
                c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
                c.waitTicks(5);
            }
            aimAtSide(0, Y, 3);
            c.waitTicks(2);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            c.waitTicks(6);
            Kit.combo(c, InputConstants.KEY_R);
            String recorded = stoneAt();
            Checks.expect(recorded.equals("-1,1"), "while recording the stone ended up at x=" + recorded);
            MacroProgram p = c.computeOnClient(mc -> Services.selected);
            Checks.expect(p != null && p.raw() != null, "no program from the recording");

            clearArea();
            Kit.cmd(server, "tp @a 0.9 " + Y + " 0.5 0 35");
            c.waitTicks(5);
            Kit.clearMessages(c);
            boolean[] timeline = {false};
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start: " + Kit.messages(c));
            boolean done = Kit.waitUntil(c, 20 * 30, () -> {
                if (Services.executor instanceof ActionExecutor ae && ae.isTimeline()) timeline[0] = true;
                return !Kit.running();
            });
            Checks.expect(done, "still running after 30 s");
            Checks.expect(timeline[0], "the recording did not play in timeline mode");
            String got = stoneAt();
            Checks.expect(got.equals("-1,1"), "after playing 0.4 blocks off, stone at x=" + got + " (want -1,1); messages: " + Kit.messages(c));
        });
    }

    // ------------------------------------------------------------------ helpers

    private static void reset() {
        clearArea();
        goHome();
        Kit.cmd(server, "gamemode creative @a");
        Kit.cmd(server, "item replace entity @a hotbar.0 with minecraft:stone 64");
        c.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            Services.selected = null;
        });
        c.waitTicks(3);
    }

    /** Runs p through the executor; returns the ticks it worked. Fails after timeout ticks. */
    private static long run(MacroProgram p, int timeout) {
        c.runOnClient(mc -> Services.executor.start(mc, p));
        Checks.expect(c.computeOnClient(mc -> Kit.running()), "did not start: " + c.computeOnClient(mc -> Services.executor.lastStopReason()));
        boolean done = Kit.waitUntil(c, timeout, () -> !Kit.running());
        if (!done) {
            c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
            throw new AssertionError("still running after " + timeout + " ticks: " + c.computeOnClient(mc -> ((ActionExecutor) Services.executor).activity()));
        }
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        Checks.expect(why == null || why.isEmpty(), "stopped: " + why);
        return c.computeOnClient(mc -> ((ActionExecutor) Services.executor).elapsedTicks());
    }

    /** Blocks in the row z (at feet level, x from..to) that are not want, as "x=id ". */
    private static String row(String want, int from, int to, int z) {
        StringBuilder bad = new StringBuilder();
        for (int x = from; x <= to; x++) {
            String got = Kit.block(server, new BlockPos(x, Y, z));
            if (!got.equals(want)) bad.append(x).append('=').append(got).append(' ');
        }
        return bad.toString();
    }

    /** x of every stone at feet level in rows z=3..4, "a,b". */
    private static String stoneAt() {
        List<String> xs = new ArrayList<>();
        for (int z = 3; z <= 4; z++) {
            for (int x = -4; x <= 4; x++) {
                if (Kit.block(server, new BlockPos(x, Y, z)).equals("minecraft:stone")) xs.add(z == 3 ? "" + x : x + "@z" + z);
            }
        }
        return String.join(",", xs);
    }

    private static void aimAt(double x, double y, double z) {
        float[] aim = c.computeOnClient(mc -> {
            net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
            double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
            return new float[]{(float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0),
                    (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)))};
        });
        c.getInput().lookAt(aim[0], aim[1]);
    }

    /** Near the +x edge of the north (facing the player) side of the block at x,y,z. */
    private static void aimAtSide(int x, int y, int z) {
        aimAt(x + 0.85, y + 0.5, z);
    }
}
