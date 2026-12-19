package dev.buildingmod.macro.gametest;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.modules.TaskStatus;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.capture.EventCodec;
import dev.buildingmod.macro.exec.ActionExecutor;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Rotation;

import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Hotbar and inventory changes during playback must not stop the run (thread "Smooth hotbar and
 * inventory actions"). Survival world, real client:
 * <ul>
 *   <li>HB1 an item only in the main inventory is in the hand in the same tick, in the slot that ran out</li>
 *   <li>HB2 a pickaxe only in the main inventory is in the hand in the same tick</li>
 *   <li>HB3 a build whose blocks come one by one from the main inventory takes no longer than with a full stack in hand</li>
 *   <li>HB4 frame replay: the recorded slot gets the recorded block from the inventory before the click</li>
 *   <li>HB5 frame replay with the block missing: no other block is placed instead, and the player is told</li>
 * </ul>
 * Unlike the feature report these checks are hard: any failure fails the job.
 */
@SuppressWarnings("UnstableApiUsage")
public class HotbarSmoothTest implements FabricClientGameTest {
    private static final int Y = -60;
    private ClientGameTestContext c;
    private TestSingleplayerContext sp;
    private final List<String> failed = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        c = context;
        Settings.offerResume = false;
        try {
            Path seen = dev.buildingmod.macro.config.ConfigPaths.root().resolve("welcome_seen");
            Files.createDirectories(seen.getParent());
            Files.writeString(seen, "hotbar test");
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write welcome_seen", e);
        }
        try (TestSingleplayerContext s = context.worldBuilder().create()) {
            sp = s;
            c.waitTicks(20);
            c.setScreen(() -> null);
            s.getConnection().waitForChunksRender();
            cmd("gamerule doMobSpawning false");
            cmd("gamerule doDaylightCycle false");
            cmd("time set day");
            cmd("gamemode survival @a");
            cmd("effect give @a minecraft:saturation 1000 10 true");
            cmd("effect give @a minecraft:resistance 1000 10 true");
            c.runOnClient(mc -> ((ActionExecutor) Services.executor).setLoop(false));

            check("HB1", "item from the main inventory in hand at once, in the slot that ran out", this::instantSwap);
            check("HB2", "tool from the main inventory in hand at once", this::instantTool);
            check("HB3", "refills from the inventory add no pause to a build", this::noPauseBuild);
            check("HB4", "frame replay puts the recorded block in the recorded slot", this::timelineFill);
            check("HB5", "frame replay never places another block when the recorded one is missing", this::timelineMissing);
        }
        if (!failed.isEmpty()) throw new AssertionError("hotbar checks failed: " + failed);
    }

    // ------------------------------------------------------------------ checks

    private void instantSwap() {
        reset();
        cmd("item replace entity @a hotbar.0 with minecraft:dirt 5");
        cmd("item replace entity @a container.20 with minecraft:cobblestone 64");
        select(4);
        c.waitTicks(3);
        Object[] r = c.computeOnClient(mc -> {
            TaskStatus s = Services.inventory.ensureSelected(mc, "minecraft:cobblestone", 1);
            return new Object[]{s.state(), id(mc.player.getMainHandItem()), mc.player.getInventory().getSelectedSlot()};
        });
        expect(r[0] == TaskStatus.State.DONE, "ensureSelected returned " + r[0] + " on the first tick (should be DONE)");
        expect("minecraft:cobblestone".equals(r[1]), "hand holds " + r[1]);
        expect(((Integer) r[2]) == 4, "selected slot jumped to " + r[2] + " (the empty selected slot 4 should be refilled)");
        c.waitTicks(5);
        String server = sp.getServer().computeOnServer(srv ->
                id(srv.getPlayerList().getPlayers().get(0).getInventory().getItem(4)));
        expect("minecraft:cobblestone".equals(server), "server inventory slot 4 holds " + server);
    }

    private void instantTool() {
        reset();
        for (int i = 0; i < 9; i++) cmd("item replace entity @a hotbar." + i + " with minecraft:dirt 1");
        cmd("item replace entity @a container.25 with minecraft:iron_pickaxe");
        select(2);
        c.waitTicks(3);
        Object[] r = c.computeOnClient(mc -> {
            TaskStatus s = V3Services.tools.ensureTool(mc, "minecraft:stone");
            return new Object[]{s.state(), id(mc.player.getMainHandItem())};
        });
        expect(r[0] == TaskStatus.State.DONE, "ensureTool returned " + r[0] + " on the first tick (should be DONE)");
        expect("minecraft:iron_pickaxe".equals(r[1]), "hand holds " + r[1]);
    }

    private void noPauseBuild() {
        List<MacroAction> six = new ArrayList<>();
        for (int x = -3; x <= 2; x++) six.add(new MacroAction.PlaceBlock(0, new BlockPos(x, 0, 2), "minecraft:stone", Direction.UP));

        reset();
        cmd("item replace entity @a hotbar.0 with minecraft:stone 64");
        select(0);
        long withStack = runTicks(program("hotbar stack", six));
        expect(countRow("minecraft:stone") == 6, "full stack: placed " + countRow("minecraft:stone") + " of 6");

        reset();
        for (int i = 0; i < 6; i++) cmd("item replace entity @a container." + (9 + i) + " with minecraft:stone 1");
        select(0);
        // The server set the 6 slots; on a slow CI machine the client may not have them yet, and a build started
        // then misses a block (one fix pass, ~30 ticks) although refills are instant. Start only once they arrived.
        boolean synced = Kit.waitUntil(c, 100, () -> c.computeOnClient(mc -> {
            int n = 0;
            for (int i = 9; i < 15; i++) if ("minecraft:stone".equals(id(mc.player.getInventory().getItem(i)))) n++;
            return n == 6;
        }));
        expect(synced, "the client never saw the 6 stones in its inventory");
        long refills = runTicks(program("hotbar refills", six));
        expect(countRow("minecraft:stone") == 6, "one by one: placed " + countRow("minecraft:stone") + " of 6");
        Checks.LOG.info("[HB3] full stack {} ticks, 6 refills {} ticks", withStack, refills);
        expect(refills - withStack <= 3, "6 refills from the inventory took " + refills + " ticks, the same build with a "
                + "stack in hand " + withStack + " ticks (more than 3 ticks of pauses)");
    }

    private void timelineFill() {
        reset();
        cmd("item replace entity @a container.15 with minecraft:stone 5");
        select(0);
        String name = "hotbar_fill_" + System.currentTimeMillis();
        runRecording(name, "minecraft:stone");
        int stone = countArea("minecraft:stone");
        String inSlot = c.computeOnClient(mc -> id(mc.player.getInventory().getItem(0)));
        expect(stone == 1, "placed " + stone + " stone in front (want 1); messages: " + Kit.messages(c));
        expect("minecraft:stone".equals(inSlot), "recorded slot 0 holds " + inSlot);
    }

    private void timelineMissing() {
        reset();
        cmd("item replace entity @a hotbar.0 with minecraft:dirt 5");
        select(0);
        Kit.clearMessages(c);
        String name = "hotbar_missing_" + System.currentTimeMillis();
        runRecording(name, "minecraft:stone");
        int dirt = countArea("minecraft:dirt");
        expect(dirt == 0, "placed " + dirt + " dirt where the recording placed stone");
        expect(Kit.told(c, "Out of", "stone"), "not told that stone is missing; messages: " + Kit.messages(c));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * A 30-tick recording looking down in front of the player, right-clicking once at tick 10 with
     * hotbar slot 0, and its PLACE event: replayed through the executor's frame path (FrameDriver + hooks).
     */
    private void runRecording(String name, String placedBlock) {
        int clickTick = 10;
        List<Frame> frames = new ArrayList<>();
        for (int t = 0; t < 30; t++) {
            boolean click = t == clickTick;
            frames.add(new Frame(0f, 60f, 0, new boolean[]{click}, new int[]{click ? 1 : 0}));
        }
        Recording rec = new Recording(name, System.currentTimeMillis(), List.of("key.use"), List.copyOf(frames), 0.5, Y, 0.5);
        Path events = FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("recordings")
                .resolve(name + ".events");
        try {
            Files.createDirectories(events.getParent());
            try (Writer w = Files.newBufferedWriter(events, StandardCharsets.UTF_8)) {
                EventCodec.write(List.of(new CapturedEvent(clickTick, "PLACE", new BlockPos(0, Y, 1), Direction.UP,
                        placedBlock, "", -1, -1)), w);
            }
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write the events file", e);
        }
        Segment seg = new Segment(0, new BlockPos(0, Y, 0), "", List.of(new MacroAction.RawInput(0, List.copyOf(frames))));
        MacroProgram p = new MacroProgram(name, rec, List.of(seg), List.of(new Placement(new BlockPos(0, Y, 0), Rotation.NONE)), 1);
        try {
            runTicks(p);
        } finally {
            try {
                Files.deleteIfExists(events);
            } catch (java.io.IOException ignored) {
            }
        }
    }

    private static MacroProgram program(String name, List<MacroAction> actions) {
        Segment s = new Segment(0, new BlockPos(0, Y, 0), "", List.copyOf(actions));
        return new MacroProgram(name, null, List.of(s), List.of(new Placement(new BlockPos(0, Y, 0), Rotation.NONE)), 1);
    }

    /** Runs the program to the end; game ticks it took. Fails on a stop reason or a timeout. */
    private long runTicks(MacroProgram p) {
        long start = c.computeOnClient(mc -> {
            Services.executor.start(mc, p);
            return mc.level.getGameTime();
        });
        boolean done = Kit.waitUntil(c, 20 * 30, () -> !c.computeOnClient(mc -> Services.executor.isRunning()));
        long end = c.computeOnClient(mc -> mc.level.getGameTime());
        if (!done) c.runOnClient(mc -> Services.executor.stop(mc, "test timeout"));
        String why = c.computeOnClient(mc -> Services.executor.lastStopReason());
        expect(done, p.name() + ": still running after 30 s");
        expect(why == null || why.isEmpty(), p.name() + ": stopped: " + why);
        return end - start;
    }

    /** Empty survival player at 0.5 Y 0.5 looking south and down, nothing built around. */
    private void reset() {
        cmd("fill -8 " + Y + " -8 8 " + (Y + 4) + " 8 minecraft:air");
        cmd("kill @e[type=item]");
        cmd("clear @a");
        cmd("tp @a 0.5 " + Y + " 0.5 0 35");
        c.waitTicks(5);
    }

    private void select(int slot) {
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(slot));
        c.waitTicks(2);
    }

    private int countRow(String block) {
        int n = 0;
        for (int x = -3; x <= 2; x++) if (Kit.block(sp.getServer(), new BlockPos(x, Y, 2)).equals(block)) n++;
        return n;
    }

    private int countArea(String block) {
        int n = 0;
        for (int x = -3; x <= 3; x++)
            for (int y = Y; y <= Y + 2; y++)
                for (int z = -3; z <= 4; z++) if (Kit.block(sp.getServer(), new BlockPos(x, y, z)).equals(block)) n++;
        return n;
    }

    private void cmd(String command) {
        Kit.cmd(sp.getServer(), command);
    }

    private static String id(net.minecraft.world.item.ItemStack s) {
        return s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    private static void expect(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private void check(String id, String what, Checks.Body body) {
        try {
            body.run();
            Checks.LOG.info("[CHECK] PASS {} {}", id, what);
        } catch (Throwable t) {
            Checks.LOG.error("[CHECK] FAIL {} {}: {}", id, what, t.getMessage(), t);
            failed.add(id + " (" + t.getMessage() + ")");
            c.runOnClient(mc -> {
                if (Services.executor.isRunning()) Services.executor.stop(mc, "test cleanup");
            });
        }
    }
}
