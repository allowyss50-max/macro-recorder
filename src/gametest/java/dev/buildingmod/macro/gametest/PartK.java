package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.keys.ComboKeys;
import dev.buildingmod.macro.ui.SettingsScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.phys.Vec3;

/**
 * TEST_GUIDE part K (keys: P and P + a key). K1–K4 are A4, A11, A12 in part A. Runs in the test
 * world before part B, standing still at home.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartK extends TestWorld {
    private static final String RECORD = "key.macrorecorder.record";
    private static final String PLAY = "key.macrorecorder.play";

    @Override
    void run() {
        Checks.check("K5", "P+S while standing still: playback starts, no step back", () -> {
            goHome();
            MacroProgram before = c.computeOnClient(mc -> Services.selected);
            // Nothing selected: P+S only says so, so any movement could only come from the S key itself.
            c.runOnClient(mc -> Services.selected = null);
            try {
                Vec3 start = c.computeOnClient(mc -> mc.player.position());
                int p = ComboKeys.prefix();
                c.getInput().holdKey(p);
                c.waitTick();
                c.getInput().holdKey(InputConstants.KEY_S);
                boolean down = false;
                for (int i = 0; i < 8; i++) {
                    c.waitTick();
                    down |= c.computeOnClient(mc -> mc.options.keyDown.isDown());
                }
                c.getInput().releaseKey(InputConstants.KEY_S);
                c.waitTick();
                c.getInput().releaseKey(p);
                c.waitTicks(5);
                Vec3 end = c.computeOnClient(mc -> mc.player.position());
                Checks.expect(!down, "the S key reached Minecraft (walk back) while P was held");
                Checks.expect(start.distanceTo(end) < 0.05, "the player moved " + start.distanceTo(end) + " blocks");
                Checks.expect(Kit.screen(c) == null, "a screen opened: " + Kit.screenName(c));
            } finally {
                c.runOnClient(mc -> Services.selected = before);
                c.runOnClient(mc -> {
                    if (Kit.running()) Services.executor.stop(mc, "test done");
                });
            }
        });
        Checks.check("K6", "typing a p in chat opens nothing of the mod", () -> {
            Kit.key(c, InputConstants.KEY_T);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("ChatScreen")),
                    "T did not open the chat: " + Kit.screenName(c));
            c.getInput().pressKey(InputConstants.KEY_P);
            c.getInput().typeChars("hop p");
            c.getInput().pressKey(InputConstants.KEY_R); // as if P+R
            c.waitTicks(5);
            Checks.expect(Kit.screenName(c).equals("ChatScreen"), "chat was replaced by " + Kit.screenName(c));
            Checks.expect(!c.computeOnClient(mc -> MacroServices.capture.isRecording()), "started recording from chat");
            String typed = c.computeOnClient(mc -> {
                for (AbstractWidget w : Kit.widgets(mc.gui.screen())) {
                    if (w instanceof net.minecraft.client.gui.components.EditBox e) return e.getValue();
                }
                return "?";
            });
            Checks.expect(typed.contains("hop p"), "chat box has \"" + typed + "\"");
            Kit.key(c, InputConstants.KEY_ESCAPE);
            c.waitTicks(3);
            Checks.expect(Kit.screen(c) == null, "Esc left " + Kit.screenName(c));
        });
        Checks.check("K7", "Keys tab: main key P → O; O opens settings, O+R records", () -> {
            try {
                openKeysTab();
                clickExact(ComboKeys.keyName(InputConstants.KEY_P));
                c.getInput().pressKey(InputConstants.KEY_O);
                c.waitTicks(3);
                Checks.expect(ComboKeys.prefix() == InputConstants.KEY_O, "main key is " + ComboKeys.keyName(ComboKeys.prefix()));
                Kit.closeScreen(c);
                Kit.key(c, InputConstants.KEY_O);
                Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SettingsScreen")),
                        "tapping O opened " + Kit.screenName(c));
                Kit.closeScreen(c);
                Kit.key(c, InputConstants.KEY_P);
                c.waitTicks(5);
                Checks.expect(Kit.screen(c) == null, "P still opens " + Kit.screenName(c));
                Kit.combo(c, InputConstants.KEY_R); // Kit.combo uses the current main key (O)
                Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "O+R did not record");
                c.runOnClient(mc -> MacroServices.capture.cancel());
            } finally {
                defaults();
            }
            Checks.expect(ComboKeys.prefix() == InputConstants.KEY_P, "Default keys did not put P back");
        });
        Checks.check("K8", "Keys tab: Play gets R, Record gets Play's old key (swap)", () -> {
            try {
                openKeysTab();
                clickExact("P+S");
                c.getInput().pressKey(InputConstants.KEY_R);
                c.waitTicks(3);
                int play = c.computeOnClient(mc -> ComboKeys.combo(PLAY));
                int rec = c.computeOnClient(mc -> ComboKeys.combo(RECORD));
                Checks.expect(play == InputConstants.KEY_R, "Play is P+" + ComboKeys.keyName(play));
                Checks.expect(rec == InputConstants.KEY_S, "Record is P+" + ComboKeys.keyName(rec) + " (wanted the swap to S)");
                c.takeScreenshot("feature-k8-swap");
            } finally {
                defaults();
            }
        });
        Checks.check("K9", "changed keys are still there after a restart (read back from keys.json)", () -> {
            try {
                c.runOnClient(mc -> {
                    ComboKeys.setPrefix(InputConstants.KEY_O);
                    ComboKeys.setCombo(RECORD, InputConstants.KEY_T);
                    ComboKeys.save();
                    ComboKeys.resetDefaults(); // what a fresh start has before reading the file
                    ComboKeys.load();
                });
                int prefix = c.computeOnClient(mc -> ComboKeys.prefix());
                int rec = c.computeOnClient(mc -> ComboKeys.combo(RECORD));
                Checks.expect(prefix == InputConstants.KEY_O, "main key after reload: " + ComboKeys.keyName(prefix));
                Checks.expect(rec == InputConstants.KEY_T, "Record after reload: " + ComboKeys.keyName(rec));
            } finally {
                defaults();
            }
        });
    }

    private static void openKeysTab() {
        c.setScreen(() -> SettingsScreen.atTab(null, SettingsScreen.KEYS_TAB));
        c.waitTicks(3);
    }

    /** Clicks the button whose text is exactly label ("P" would also match "P+R" with Kit.click). */
    private static void clickExact(String label) {
        boolean ok = c.computeOnClient(mc -> {
            for (AbstractWidget w : Kit.widgets(mc.gui.screen())) {
                if (w instanceof Button b && b.visible && b.active && b.getMessage().getString().equals(label)) {
                    b.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                    return true;
                }
            }
            return false;
        });
        Checks.expect(ok, "no button \"" + label + "\" on " + Kit.screenName(c) + ": " + Kit.labels(c));
        c.waitTicks(3);
    }

    /** Every key back to the default, saved (like ↺ Default keys). */
    private static void defaults() {
        c.runOnClient(mc -> {
            ComboKeys.captureNext(null);
            ComboKeys.resetDefaults();
            ComboKeys.save();
        });
        Kit.closeScreen(c);
    }
}
