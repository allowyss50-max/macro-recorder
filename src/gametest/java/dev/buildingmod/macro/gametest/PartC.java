package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.v3.V3Services;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ItemSources;
import dev.buildingmod.macro.exec.ActionExecutor;
import dev.buildingmod.macro.homes.HomesInit;
import dev.buildingmod.macro.preview.PreviewLayout;
import dev.buildingmod.macro.ui.Ui;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** TEST_GUIDE part C (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartC extends TestWorld {
    @Override
    void run() {
        // Loop off, whatever Part B left behind (a failed B7 skips its own F8).
        c.runOnClient(mc -> {
            MacroServices.playback.setLoop(false);
            if (Services.executor instanceof ActionExecutor ae) ae.setLoop(false);
        });
        Checks.check("C1", "My recordings lists the recording, selected", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            c.waitTicks(3);
            Checks.expect(Kit.hasButton(c, "Select"), "no rows: " + Kit.labels(c));
            c.takeScreenshot("feature-c1-library");
            // The green ▶ marks the row whose name is the selected program.
            String sel = c.computeOnClient(mc -> Services.selected == null ? null : Services.selected.name());
            List<String> names = c.computeOnClient(mc -> new ArrayList<>(Services.library.names()));
            Checks.expect(sel != null && names.contains(sel), "selected " + sel + " is not in the list " + names);
            // "Save last recording" adds another copy.
            Kit.click(c, "✚ Save last");
            List<String> more = c.computeOnClient(mc -> new ArrayList<>(Services.library.names()));
            Checks.expect(more.size() == names.size() + 1, "Save last recording: " + names.size() + " -> " + more.size()
                    + " recordings; message: " + screenMessage());
            more.removeAll(names);
            c.runOnClient(mc -> {
                try {
                    for (String n : more) Services.library.delete(n);
                } catch (java.io.IOException ignored) {
                }
            });
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            c.waitTicks(3);
        });
        Checks.check("C2", "+ three times makes it ×4", () -> {
            Kit.click(c, "+");
            Kit.click(c, "+");
            Kit.click(c, "+");
            String name = recorded.name();
            int reps = c.computeOnClient(mc -> Services.library.load(name).map(MacroProgram::repetitions).orElse(-1));
            Checks.expect(reps == 4, "repetitions = " + reps);
        });
        Checks.check("C3", "Select, P+S runs it 4 times", () -> {
            Kit.click(c, "Select");
            Kit.closeScreen(c);
            clearArea();
            goHome();
            Kit.combo(c, InputConstants.KEY_S);
            int reps = c.computeOnClient(mc -> Services.executor instanceof ActionExecutor ae ? ae.repetitions() : -1);
            c.waitTicks(10);
            String badge = badge();
            Kit.combo(c, InputConstants.KEY_X);
            Checks.expect(reps == 4, "runs " + reps + " times");
            Checks.expect(badge.contains("%") && badge.contains("bar=yes") && badge.contains("of 4"),
                    "badge while playing: " + badge);
            // back to 1 for the next tests
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            for (int i = 0; i < 3; i++) Kit.click(c, "-");
            Kit.click(c, "Select");
            Kit.closeScreen(c);
            recorded = c.computeOnClient(mc -> Services.selected);
        });
        Checks.check("C4", "holding a stick shows the preview help", () -> {
            Kit.clearMessages(c);
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
            c.waitTicks(15);
            Checks.expect(Kit.told(c, "right-click"), "no help: " + Kit.messages(c));
            c.takeScreenshot("feature-c4-preview");
        });
        Checks.check("C5", "right-click moves the build, P+S builds there", () -> {
            BlockPos before = origin();
            BlockPos target = new BlockPos(0, Y - 1, 8);
            // Aim at the middle of the block's top (aiming at its centre from this low angle hits the ground earlier).
            float[] aim = c.computeOnClient(mc -> {
                net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
                double dx = target.getX() + 0.5 - eye.x, dy = target.getY() + 1.0 - eye.y, dz = target.getZ() + 0.5 - eye.z;
                float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                return new float[]{yaw, pitch};
            });
            c.getInput().lookAt(aim[0], aim[1]);
            c.waitTicks(2);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            c.waitTicks(5);
            BlockPos after = origin();
            Checks.expect(after.equals(target.above()), "build origin " + before.toShortString() + " -> " + after.toShortString()
                    + " (wanted " + target.above().toShortString() + ")");
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 20 * 40, () -> !Kit.running()), "still running after 40 s");
            BlockPos offset = after.subtract(recorded.segments().get(0).recordedOrigin());
            checkBuilt(offset, " at the new spot");
        });
        Checks.check("C6", "sneak + right-click turns it", () -> {
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
            c.waitTicks(2);
            c.getInput().holdShift();
            c.getInput().lookAt(new BlockPos(0, Y - 1, 8));
            c.waitTicks(3);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            c.waitTicks(3);
            c.getInput().releaseShift();
            Rotation r = c.computeOnClient(mc -> PreviewLayout.placementFor(Services.selected, 0).rotation());
            Checks.expect(r != Rotation.NONE, "rotation is still " + r);
        });
        Checks.check("C7", "arrow keys move it 1 block, Home puts it back", () -> {
            BlockPos a = origin();
            Kit.key(c, InputConstants.KEY_UP);
            BlockPos b = origin();
            Checks.expect(a.distManhattan(b) == 1, "up arrow moved " + a.toShortString() + " -> " + b.toShortString());
            Kit.key(c, InputConstants.KEY_PAGEUP);
            Checks.expect(origin().getY() == b.getY() + 1, "page up did not raise it");
            Kit.key(c, InputConstants.KEY_HOME);
            Placement p = c.computeOnClient(mc -> PreviewLayout.placementFor(Services.selected, 0));
            Checks.expect(p.origin().equals(recorded.segments().get(0).recordedOrigin()), "Home did not put it back: " + p);
        });
        Checks.check("C8", "V hides and shows the preview", () -> {
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_V);
            Checks.expect(Kit.told(c, "hidden"), "no message: " + Kit.messages(c));
            Kit.combo(c, InputConstants.KEY_V);
            Checks.expect(Kit.told(c, "shown"), "no 'shown' message: " + Kit.messages(c));
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        });
        Checks.check("C10", "Share, then Import file…", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            c.waitTicks(3);
            int before = c.computeOnClient(mc -> Services.library.names().size());
            Kit.click(c, "⇪"); // "⇪ Share" (just "⇪" on small windows)
            Path shared = ConfigPaths.shared();
            long files;
            try (var s = Files.list(shared)) {
                files = s.filter(p -> p.toString().endsWith(".mcmacro")).count();
            }
            Checks.expect(files >= 1, "no .mcmacro file in " + shared);
            Checks.expect(screenMessage().contains(".mcmacro"), "message does not say which file: " + screenMessage());
            Kit.click(c, "⇩ Import");
            Checks.expect(Kit.screenName(c).equals("ImportScreen"), "import screen did not open");
            c.takeScreenshot("feature-c10-import");
            Checks.expect(Kit.hasButton(c, "Add again"), "shared file not listed: " + Kit.labels(c));
            Kit.click(c, "Add again", 0); // adds a second copy, "(2)"
            Kit.waitUntil(c, 10, () -> true);
            int after = c.computeOnClient(mc -> Services.library.names().size());
            Checks.expect(after == before + 1, "recordings " + before + " -> " + after + "; buttons: " + Kit.labels(c));
            Kit.closeScreen(c);
        });
        Checks.check("C11", "Delete asks first, then deletes", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.ui.LibraryScreen(null));
            c.waitTicks(3);
            int before = c.computeOnClient(mc -> Services.library.names().size());
            Kit.click(c, "Delete", before - 1);
            Checks.expect(Kit.hasButton(c, "Sure?"), "no 'Sure?': " + Kit.labels(c));
            int mid = c.computeOnClient(mc -> Services.library.names().size());
            Checks.expect(mid == before, "deleted after one click");
            Kit.click(c, "Sure?");
            int after = c.computeOnClient(mc -> Services.library.names().size());
            Checks.expect(after == before - 1, "recordings " + before + " -> " + after);
            Kit.closeScreen(c);
            c.runOnClient(mc -> Services.selected = recorded);
        });
        Checks.check("C9", "a teleport in a recording makes 2 parts, moving one leaves the other", PartC::twoParts);
        Checks.check("C6b", "a turned build places stairs facing the turned way", PartC::turnedStairs);
        c.runOnClient(mc -> {
            Services.selected = recorded;
            mc.player.getInventory().setSelectedSlot(0);
        });
        c.waitTicks(2);
    }

    /** The message line of the open screen (field "message"), or "?" if it has none. */
    static String screenMessage() {
        return c.computeOnClient(mc -> {
            try {
                var s = mc.gui.screen();
                if (s == null) return "(no screen)";
                var f = s.getClass().getDeclaredField("message");
                f.setAccessible(true);
                return String.valueOf(f.get(s));
            } catch (ReflectiveOperationException e) {
                return "?";
            }
        });
    }

    /** The status badge as text: "LABEL right | info | bar=yes/no". */
    static String badge() {
        return c.computeOnClient(mc -> {
            try {
                var m = Class.forName("dev.buildingmod.macro.ui.StatusHud").getDeclaredMethod("badge");
                m.setAccessible(true);
                Object b = m.invoke(null);
                if (b == null) return "(no badge)";
                java.util.function.Function<String, Object> get = n -> {
                    try {
                        var a = b.getClass().getDeclaredMethod(n);
                        a.setAccessible(true);
                        return a.invoke(b);
                    } catch (ReflectiveOperationException e) {
                        return "?";
                    }
                };
                return get.apply("label") + " " + get.apply("right") + " | " + get.apply("info") + " | bar="
                        + (((Number) get.apply("progress")).doubleValue() >= 0 ? "yes" : "no");
            } catch (ReflectiveOperationException e) {
                return "? " + e;
            }
        });
    }

    /**
     * C6 for real: record placing stairs (looking south, so they face south), turn the build 90° with
     * sneak + right-click, play it, and the stairs must face the turned way (west for clockwise).
     */
    private static void turnedStairs() {
        clearArea();
        goHome();
        Kit.cmd(server, "item replace entity @a hotbar.2 with minecraft:oak_stairs 16");
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        c.waitTicks(3);
        Kit.combo(c, InputConstants.KEY_R);
        BlockPos ground = new BlockPos(0, Y - 1, 2);
        PartB.aimAtTop(ground);
        c.waitTicks(2);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        c.waitTicks(6);
        Kit.combo(c, InputConstants.KEY_R);
        String recordedFacing = stairsFacing(ground.above());
        MacroProgram st = c.computeOnClient(mc -> Services.selected);
        try {
            Checks.expect(recordedFacing.equals("south"), "stairs placed while recording face " + recordedFacing + " (want south)");
            Checks.expect(st != null && st != recorded, "no new program");
            clearArea();
            goHome();
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
            c.waitTicks(3);
            c.getInput().holdShift();
            c.getInput().lookAt(new BlockPos(0, Y - 1, 6));
            c.waitTicks(3);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            c.waitTicks(3);
            c.getInput().releaseShift();
            Placement pl = c.computeOnClient(mc -> PreviewLayout.placementFor(Services.selected, 0));
            Checks.expect(pl.rotation() == Rotation.CLOCKWISE_90, "rotation after sneak + right-click: " + pl.rotation());
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            goHome();
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_S);
            Checks.expect(Kit.waitUntil(c, 20 * 30, () -> !Kit.running()), "still running after 30 s");
            List<String> found = server.computeOnServer(sv -> {
                List<String> out = new ArrayList<>();
                for (BlockPos q : BlockPos.betweenClosed(-12, Y, -12, 12, Y + 3, 12)) {
                    var state = sv.overworld().getBlockState(q);
                    if (state.is(net.minecraft.world.level.block.Blocks.OAK_STAIRS)) {
                        out.add(q.toShortString() + " facing " + state.getValue(net.minecraft.world.level.block.StairBlock.FACING).getName());
                    }
                }
                return out;
            });
            BlockPos want = pl.toWorld(ground.above().subtract(st.segments().get(0).recordedOrigin()));
            Checks.expect(found.size() == 1, "stairs after the turned run: " + found + " (want 1 at " + want.toShortString()
                    + "); messages: " + Kit.messages(c));
            Checks.expect(found.get(0).endsWith("facing west"), "turned stairs: " + found.get(0) + " (want facing west)");
            c.takeScreenshot("feature-c6-turned-stairs");
        } finally {
            c.runOnClient(mc -> {
                try {
                    if (st != null && st != recorded) Services.library.delete(st.name());
                } catch (java.io.IOException ignored) {
                }
                Services.selected = recorded;
                mc.player.getInventory().setSelectedSlot(0);
            });
            Kit.cmd(server, "item replace entity @a hotbar.2 with minecraft:air");
            clearArea();
            goHome();
        }
    }

    private static String stairsFacing(BlockPos pos) {
        return server.computeOnServer(sv -> {
            var state = sv.overworld().getBlockState(pos);
            return state.is(net.minecraft.world.level.block.Blocks.OAK_STAIRS)
                    ? state.getValue(net.minecraft.world.level.block.StairBlock.FACING).getName() : "(no stairs: " + state + ")";
        });
    }

    private static BlockPos originOf(int segment) {
        return c.computeOnClient(mc -> PreviewLayout.placementFor(Services.selected, segment).origin());
    }

    private static void placeBelowFront() {
        BlockPos feet = c.computeOnClient(mc -> mc.player.blockPosition());
        c.getInput().lookAt(new BlockPos(feet.getX(), Y - 1, feet.getZ() + 2));
        c.waitTicks(2);
        c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        c.waitTicks(6);
    }

    private static void twoParts() {
        clearArea();
        goHome();
        c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        c.waitTicks(2);
        Kit.combo(c, InputConstants.KEY_R);
        placeBelowFront();
        // Like typing /tp (or /home) in chat; the server tp is only a fallback if the command is not allowed.
        c.runOnClient(mc -> mc.player.connection.sendCommand("tp @s 12.5 " + Y + " 0.5"));
        if (!Kit.waitUntil(c, 20, () -> Minecraft().player.getX() > 10)) {
            Kit.cmd(server, "tp @a 12.5 " + Y + " 0.5");
            c.waitTicks(10);
        }
        c.waitTicks(10);
        placeBelowFront();
        Kit.combo(c, InputConstants.KEY_R);
        MacroProgram two = c.computeOnClient(mc -> Services.selected);
        try {
            Checks.expect(two != null && two != recorded, "no new program");
            Checks.expect(two.segments().size() == 2, "parts: " + two.segments().size());
            c.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
            c.waitTicks(3);
            Kit.clearMessages(c);
            c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            c.waitTicks(3);
            Checks.expect(Kit.told(c, "part 2 of 2"), "left-click with the stick: " + Kit.messages(c));
            BlockPos a0 = originOf(0), b0 = originOf(1);
            Kit.key(c, InputConstants.KEY_PAGEUP);
            BlockPos a1 = originOf(0), b1 = originOf(1);
            Checks.expect(a0.equals(a1), "part 1 moved too: " + a0.toShortString() + " -> " + a1.toShortString());
            Checks.expect(b1.getY() == b0.getY() + 1, "part 2 did not go up: " + b0.toShortString() + " -> " + b1.toShortString());
            c.takeScreenshot("feature-c9-two-parts");
        } finally {
            c.runOnClient(mc -> {
                try {
                    if (two != null && two != recorded) Services.library.delete(two.name());
                } catch (java.io.IOException ignored) {
                }
            });
            goHome();
        }
    }
}
