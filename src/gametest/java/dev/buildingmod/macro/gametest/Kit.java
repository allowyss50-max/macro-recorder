package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.ui.Notice;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Small helpers for the in-game tests. */
@SuppressWarnings("UnstableApiUsage")
final class Kit {
    private Kit() {}

    static void key(ClientGameTestContext c, int key) {
        c.getInput().pressKey(key);
        c.waitTicks(3);
    }

    /** The mod's combo: hold the main key (P), press the key, let go of P. */
    static void combo(ClientGameTestContext c, int key) {
        int p = dev.buildingmod.macro.keys.ComboKeys.prefix();
        c.getInput().holdKey(p);
        c.waitTick();
        c.getInput().pressKey(key);
        c.waitTick();
        c.getInput().releaseKey(p);
        c.waitTicks(3);
    }

    /**
     * Waits until the condition holds or the ticks run out. The condition runs on the test thread
     * between ticks (the client is idle then), so it may read client state and call the server.
     */
    static boolean waitUntil(ClientGameTestContext c, int ticks, BooleanSupplier cond) {
        for (int i = 0; i < ticks; i++) {
            try {
                if (cond.getAsBoolean()) return true;
            } catch (RuntimeException ignored) {
                // e.g. the player is not there for a moment
            }
            c.waitTick();
        }
        try {
            return cond.getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }


    static Screen screen(ClientGameTestContext c) {
        return c.computeOnClient(mc -> mc.gui.screen());
    }

    static List<AbstractWidget> widgets(Screen s) {
        List<AbstractWidget> out = new ArrayList<>();
        if (s == null) return out;
        for (GuiEventListener l : s.children()) if (l instanceof AbstractWidget w) out.add(w);
        return out;
    }

    /** Clicks the n-th (0-based) visible, active button whose text starts with label. */
    static void click(ClientGameTestContext c, String label, int n) {
        boolean ok = c.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            int seen = 0;
            for (AbstractWidget w : widgets(s)) {
                if (w instanceof Button b && b.visible && b.active && b.getMessage().getString().startsWith(label)) {
                    if (seen++ == n) {
                        b.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                        return true;
                    }
                }
            }
            return false;
        });
        Checks.expect(ok, "no button \"" + label + "\" (#" + n + ") on " + screenName(c) + "; buttons: " + labels(c));
        c.waitTicks(3);
    }

    static void click(ClientGameTestContext c, String label) {
        click(c, label, 0);
    }

    static boolean hasButton(ClientGameTestContext c, String label) {
        return c.computeOnClient(mc -> {
            for (AbstractWidget w : widgets(mc.gui.screen())) {
                if (w instanceof Button b && b.visible && b.getMessage().getString().startsWith(label)) return true;
            }
            return false;
        });
    }

    static String labels(ClientGameTestContext c) {
        return c.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (AbstractWidget w : widgets(mc.gui.screen())) {
                if (w instanceof Button b) sb.append(sb.isEmpty() ? "" : ", ").append(b.getMessage().getString());
            }
            return sb.toString();
        });
    }

    /** Types into the n-th text box of the screen (replacing its text). */
    static void type(ClientGameTestContext c, int n, String text) {
        boolean ok = c.computeOnClient(mc -> {
            int seen = 0;
            for (AbstractWidget w : widgets(mc.gui.screen())) {
                if (w instanceof EditBox e && seen++ == n) {
                    e.setValue(text);
                    return true;
                }
            }
            return false;
        });
        Checks.expect(ok, "no text box #" + n + " on " + screenName(c));
        c.waitTicks(2);
    }

    /** A private field of the open screen (its message line, a list...), read on the client thread; null if none. */
    static Object screenField(ClientGameTestContext c, String name) {
        return c.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            for (Class<?> k = s == null ? null : s.getClass(); k != null; k = k.getSuperclass()) {
                try {
                    java.lang.reflect.Field f = k.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(s);
                } catch (NoSuchFieldException e) {
                    // look in the parent class
                } catch (ReflectiveOperationException e) {
                    return null;
                }
            }
            return null;
        });
    }

    /** The message line of the open mod screen ("" when none). */
    static String screenMessage(ClientGameTestContext c) {
        Object m = screenField(c, "message");
        return m == null ? "" : m.toString();
    }

    /** Simple class name of the open screen, "" when none. Reads it on the client thread. */
    static String screenName(ClientGameTestContext c) {
        return c.computeOnClient(mc -> mc.gui.screen() == null ? "" : mc.gui.screen().getClass().getSimpleName());
    }

    static void closeScreen(ClientGameTestContext c) {
        c.setScreen(() -> null);
        c.waitTicks(2);
    }

    // ---- messages ----------------------------------------------------------------------------

    static void clearMessages(ClientGameTestContext c) {
        c.runOnClient(mc -> Notice.clearHistory());
    }

    /** True if the player was told something containing all the given words (any case). */
    static boolean told(ClientGameTestContext c, String... words) {
        return c.computeOnClient(mc -> {
            for (String m : Notice.history()) {
                String low = m.toLowerCase();
                boolean all = true;
                for (String w : words) all &= low.contains(w.toLowerCase());
                if (all) return true;
            }
            return false;
        });
    }

    static String messages(ClientGameTestContext c) {
        List<String> h = c.computeOnClient(mc -> Notice.history());
        return String.join(" | ", h);
    }

    // ---- world -------------------------------------------------------------------------------

    static String block(TestServerContext server, BlockPos pos) {
        return server.computeOnServer(s -> BuiltInRegistries.BLOCK.getKey(s.overworld().getBlockState(pos).getBlock()).toString());
    }

    static void cmd(TestServerContext server, String command) {
        server.runCommand(command);
    }

    static int count(MacroProgram p, Predicate<MacroAction> what) {
        int n = 0;
        if (p == null || p.segments() == null) return 0;
        for (Segment s : p.segments()) for (MacroAction a : s.actions()) if (what.test(a)) n++;
        return n;
    }

    static boolean running() {
        return Services.executor != null && Services.executor.isRunning();
    }
}
