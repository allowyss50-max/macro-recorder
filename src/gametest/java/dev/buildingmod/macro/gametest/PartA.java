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
import dev.buildingmod.macro.keys.ComboKeys;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** TEST_GUIDE part A (see docs/TEST_GUIDE.md). */
@SuppressWarnings("UnstableApiUsage")
final class PartA extends TestWorld {
    @Override
    void run() {
        Checks.check("A2", "welcome screen on the first world join", () -> {
            boolean shown = Kit.waitUntil(c, 60, () -> Kit.screenName(c).equals("WelcomeScreen"));
            Checks.expect(shown, "no welcome screen; screen = " + Kit.screenName(c));
            c.takeScreenshot("feature-a2-welcome");
            Kit.click(c, "✔ Got it");
            Checks.expect(Kit.screen(c) == null, "Got it did not close it");
        });
        Checks.check("A3", "welcome screen does not come back", () -> {
            Checks.expect(Files.exists(ConfigPaths.root().resolve("welcome_seen")), "welcome_seen file was not written");
            c.waitTicks(20);
            Checks.expect(Kit.screen(c) == null, "a screen opened again: " + Kit.screenName(c));
        });
        Checks.check("A4", "tapping P opens settings on the Tools tab", () -> {
            Kit.key(c, InputConstants.KEY_P);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("SettingsScreen")),
                    "P opened " + Kit.screenName(c));
            Checks.expect(Kit.hasButton(c, "☰ My recordings"), "Tools tab not shown: " + Kit.labels(c));
        });
        Checks.check("A6", "Help & keys opens the welcome screen", () -> {
            Kit.click(c, "❓ Help");
            Checks.expect(Kit.screenName(c).equals("WelcomeScreen"), "opened " + Kit.screenName(c));
            Kit.closeScreen(c);
        });
        Checks.check("A7", "keys have names and don't clash", () -> {
            String problems = c.computeOnClient(mc -> {
                StringBuilder sb = new StringBuilder();
                for (KeyMapping k : mc.options.keyMappings) {
                    if (!k.getName().startsWith("key.macrorecorder")) continue;
                    String shown = net.minecraft.network.chat.Component.translatable(k.getName()).getString();
                    if (shown.equals(k.getName())) sb.append("no name: ").append(k.getName()).append("; ");
                    for (KeyMapping o : mc.options.keyMappings) {
                        // debug keys only work while F3 is held, so sharing their letter is fine
                        if (o != k && !k.isUnbound() && k.same(o) && !o.getName().startsWith("key.debug")) {
                            sb.append(k.getName()).append(" clashes with ").append(o.getName()).append("; ");
                        }
                    }
                }
                for (String cat : new String[]{"main", "settings", "homes", "queue", "reconnect", "schematic", "preview", "editor"}) {
                    String key = "key.category.macrorecorder." + cat;
                    if (net.minecraft.network.chat.Component.translatable(key).getString().equals(key)) {
                        sb.append("no category name: ").append(key).append("; ");
                    }
                }
                return sb.toString();
            });
            Checks.expect(problems.isEmpty(), problems);
        });
        Checks.check("A8", "help screen shows a changed combo", () -> {
            String shown = c.computeOnClient(mc -> {
                ComboKeys.setCombo("key.macrorecorder.record", InputConstants.KEY_T);
                String s = Ui.key("key.macrorecorder.record");
                ComboKeys.setCombo("key.macrorecorder.record", InputConstants.KEY_R);
                return s;
            });
            Checks.expect(shown.equalsIgnoreCase("P+T"), "help shows " + shown);
        });
        Checks.check("A11", "P+R records and does not open settings; P+R again stops", () -> {
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "not recording after P+R");
            Checks.expect(Kit.screen(c) == null, "a screen opened: " + Kit.screenName(c));
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(!c.computeOnClient(mc -> MacroServices.capture.isRecording()), "still recording after 2nd P+R");
            c.waitTicks(10);
            Checks.expect(Kit.screen(c) == null, "a screen opened: " + Kit.screenName(c));
        });
        Checks.check("A12", "P+E opens the editor, not the inventory", () -> {
            Kit.combo(c, InputConstants.KEY_E);
            Checks.expect(Kit.waitUntil(c, 20, () -> Kit.screenName(c).equals("EditorScreen")),
                    "P+E opened " + Kit.screenName(c));
            Kit.closeScreen(c);
        });
        Checks.check("A13", "Keys tab: change P+S to P+G, it works, then back to default", () -> {
            c.setScreen(() -> dev.buildingmod.macro.ui.SettingsScreen.atTab(null, dev.buildingmod.macro.ui.SettingsScreen.KEYS_TAB));
            c.waitTicks(2);
            Checks.expect(Kit.hasButton(c, "P+S"), "no P+S button on the Keys tab: " + Kit.labels(c));
            Kit.click(c, "P+S");
            c.getInput().pressKey(InputConstants.KEY_G);
            c.waitTicks(3);
            Checks.expect(Kit.hasButton(c, "P+G"), "key did not change: " + Kit.labels(c));
            Checks.expect(c.computeOnClient(mc -> ComboKeys.combo("key.macrorecorder.play")) == InputConstants.KEY_G,
                    "ComboKeys not updated");
            c.takeScreenshot("feature-a13-keys");
            Kit.click(c, "↺ Default keys");
            Checks.expect(c.computeOnClient(mc -> ComboKeys.combo("key.macrorecorder.play")) == InputConstants.KEY_S,
                    "Default keys did not reset P+S");
            Kit.closeScreen(c);
        });
        Checks.manual("A1", "game starts, Mod Menu lists the mod", "Mod Menu is not in the test client");
        Checks.manual("A10", "Mod Menu config button", "Mod Menu is not in the test client");
    }
}
