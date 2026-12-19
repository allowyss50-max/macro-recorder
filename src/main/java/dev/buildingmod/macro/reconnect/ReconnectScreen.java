package dev.buildingmod.macro.reconnect;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.config.ConfigInit;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Auto-reconnect on/off + base delay, and one page per server: address, how the lobby is detected
 * (scoreboard title, tab header, chat line, world/dimension regex), the pattern, the rejoin command.
 * While connected, the screen shows what the detector currently sees and whether it matches.
 */
public class ReconnectScreen extends Screen {
    private static final int WHITE = Ui.WHITE, GREY = Ui.GREY, GREEN = Ui.GREEN, RED = Ui.RED;

    private final Screen parent;
    private int index;
    private String message = "";
    private int messageColor = GREY;
    private String delayText;

    private EditBox addressBox, patternBox, commandBox, waitBox;

    public ReconnectScreen(Screen parent) {
        super(Component.literal("Reconnect"));
        this.parent = parent;
    }

    private List<ServerRule> rules() { return ReconnectConfig.servers(); }

    private ServerRule current() {
        List<ServerRule> r = rules();
        if (r.isEmpty()) return null;
        index = Math.max(0, Math.min(index, r.size() - 1));
        return r.get(index);
    }

    @Override
    protected void init() {
        int L = left(), R = L + w(), fx = fieldX(), fw = R - 6 - fx;
        boolean small = Ui.narrow(width);
        int y = Y0;
        int tw = Math.min(150, w() / 2 - 4);
        addRenderableWidget(btn("Reconnect: " + (Settings.autoReconnect ? "ON" : "OFF"), L + 4, y, tw,
                "When ON: if you lose connection to a server, the mod joins again by itself and carries on.", b -> {
            Settings.autoReconnect = !Settings.autoReconnect;
            ConfigInit.saveSettings();
            rebuildWidgets();
        }));
        if (delayText == null) delayText = Integer.toString(Settings.reconnectDelaySeconds);
        EditBox delay = new EditBox(font, R - 6 - 36, y + 1, 36, 18, Component.literal("Delay"));
        delay.setValue(delayText);
        delay.setResponder(v -> delayText = v);
        addRenderableWidget(Ui.tip(delay, "Seconds to wait before the first try (1-300). Each next try waits twice as long."));

        y = Y0 + 26;
        addRenderableWidget(btn("<", L + 4, y, 20, "Previous server", b -> page(-1)));
        addRenderableWidget(btn(">", L + 90, y, 20, "Next server", b -> page(1)));
        int ew = small ? 56 : 80, thw = small ? 84 : 120;
        addRenderableWidget(btn("✚ Empty", R - 4 - ew, y, ew, "Add a server and type its address yourself.", b -> add(new ServerRule(""))));
        addRenderableWidget(btn("✚ This server", R - 4 - ew - 4 - thw, y, thw, "Add the server you are playing on right now.", b -> addCurrent()));

        ServerRule r = current();
        if (r != null) {
            y = Y0 + 56;
            addressBox = box(fx, y, fw, r.address, v -> r.address = v.trim(), "play.example.net");
            Ui.tip(addressBox, "The server address, as in your server list.");
            y = Y0 + 78;
            int onW = small ? 44 : 70;
            addRenderableWidget(btn("Detect: " + r.detect.label, fx, y, fw - onW - 4,
                    "How the mod notices you were sent to the lobby. Click to try the next way.", b -> {
                r.detect = r.detect.next();
                rebuildWidgets();
            }));
            addRenderableWidget(btn(r.enabled ? "✔ On" : "Off", fx + fw - onW, y, onW,
                    "Turn the rules for this server on or off.", b -> {
                r.enabled = !r.enabled;
                rebuildWidgets();
            }));
            y = Y0 + 100;
            patternBox = box(fx, y, fw, r.pattern, v -> r.pattern = v, "lobby|hub");
            Ui.tip(patternBox, "Words that mean \"you are in the lobby\". Use | between words, e.g. lobby|hub.");
            y = Y0 + 134;
            commandBox = box(fx, y, fw - 64, r.rejoinCommand, v -> r.rejoinCommand = v, "server survival");
            waitBox = box(fx + fw - 30, y, 30, Integer.toString(r.delaySeconds), v -> {
                try { r.delaySeconds = Math.max(0, Math.min(60, Integer.parseInt(v.trim()))); } catch (NumberFormatException ignored) {}
            }, "3");
            Ui.tip(commandBox, "The command that takes you back from the lobby, e.g. server survival (without /).");
            Ui.tip(waitBox, "Seconds to wait in the lobby before typing the command (0-60).");
        }
        Ui.Cols fc = Ui.cols(width, r != null ? 2 : 1, 130);
        if (r != null) {
            addRenderableWidget(btn(small ? "✖ Delete" : "✖ Delete server", fc.x(0), Ui.footerY(height), fc.w(),
                    "Remove this server from the list.", b -> {
                rules().remove(r);
                save();
                rebuildWidgets();
            }));
        }
        addRenderableWidget(btn("✔ Done", fc.x(r != null ? 1 : 0), Ui.footerY(height), fc.w(), "Save and go back.", b -> onClose()));
    }

    /** Top of the first row. */
    private static final int Y0 = Ui.HEADER + 6;

    private int w() {
        return Ui.contentW(width, 408);
    }

    private int left() {
        return Ui.left(width, w());
    }

    /** x where the text boxes and buttons of the server panel start (labels are left of it). */
    private int fieldX() {
        return left() + (Ui.narrow(width) ? 72 : 86);
    }

    private Button btn(String label, int x, int y, int w, String tip, Button.OnPress press) {
        return Ui.button(label, x, y, w, tip, press);
    }

    private EditBox box(int x, int y, int w, String value, java.util.function.Consumer<String> onChange, String hint) {
        EditBox b = new EditBox(font, x, y + 1, w, 18, Component.literal(hint));
        b.setMaxLength(256);
        b.setValue(value == null ? "" : value);
        b.setHint(Component.literal(hint));
        b.setResponder(onChange);
        addRenderableWidget(b);
        return b;
    }

    private void page(int d) {
        int n = rules().size();
        if (n == 0) return;
        index = (index + d + n) % n;
        rebuildWidgets();
    }

    private void addCurrent() {
        ServerData d = minecraft.getCurrentServer();
        if (d == null) {
            show("You are not on a server right now. Join it first, or click \"Empty\" and type the address.", RED);
            return;
        }
        for (int i = 0; i < rules().size(); i++) {
            if (ReconnectLogic.sameServer(rules().get(i).address, d.ip)) {
                index = i;
                show(d.ip + " is already in the list.", GREY);
                rebuildWidgets();
                return;
            }
        }
        add(new ServerRule(d.ip));
    }

    private void add(ServerRule r) {
        rules().add(r);
        index = rules().size() - 1;
        save();
        rebuildWidgets();
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    private boolean applyDelay() {
        try {
            int v = Integer.parseInt(delayText.trim());
            if (v < 1 || v > 300) throw new NumberFormatException();
            if (v != Settings.reconnectDelaySeconds) {
                Settings.reconnectDelaySeconds = v;
                ConfigInit.saveSettings();
            }
            return true;
        } catch (NumberFormatException e) {
            show("The wait must be a whole number of seconds, from 1 to 300.", RED);
            return false;
        }
    }

    private void save() {
        if (!ReconnectConfig.save()) show("Could not save the reconnect settings. They work until you quit the game.", RED);
    }

    @Override
    public void onClose() {
        if (!applyDelay()) return;
        save();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int L = left(), R = L + w();
        Ui.row(g, L, Y0 - 3, R, Y0 + 47, 0, false);
        if (current() != null) Ui.panel(g, L, Y0 + 52, R, Y0 + 158);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        int L = left(), R = L + w(), fx = fieldX();
        boolean small = Ui.narrow(width);
        Ui.title(g, font, width, "↔", "Reconnect", "When a server kicks you or sends you to a lobby.");
        String waitLabel = small ? "Wait (s)" : "Wait (seconds)";
        g.text(font, waitLabel, R - 6 - 36 - 6 - font.width(waitLabel), Y0 + 6, GREY);
        int n = rules().size();
        g.centeredText(font, n == 0 ? "none" : (small ? "" : "Server ") + (index + 1) + " of " + n, L + 57, Y0 + 32, WHITE);
        ServerRule r = current();
        if (r == null) {
            Ui.empty(g, font, width, Y0 + 56, "↔", "No servers yet",
                    "Add a server to tell the mod how to get", "back from its lobby to your game.");
        } else {
            g.text(font, "Address", L + 6, Y0 + 62, Ui.GOLD);
            g.text(font, "Lobby when", L + 6, Y0 + 84, Ui.GOLD);
            g.text(font, "Lobby words", L + 6, Y0 + 106, Ui.GOLD);
            g.text(font, Ui.fit(font, preview(r), R - 6 - fx), fx, Y0 + 123, previewColor(r));
            g.text(font, "Go back with", L + 6, Y0 + 140, Ui.GOLD);
            g.text(font, "wait", fx + (R - 6 - fx) - 30 - 4 - font.width("wait"), Y0 + 140, GREY);
            String st = ReconnectEvents.status();
            if (!st.isEmpty() && Y0 + 162 + 9 < height - Ui.FOOTER) {
                g.centeredText(font, Ui.fit(font, st, width - 16), cx, Y0 + 162, GREY);
            }
        }
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 14, width - 20);
    }

    private boolean onThisServer(ServerRule r) {
        ServerData d = minecraft.getCurrentServer();
        return d != null && ReconnectLogic.sameServer(r.address, d.ip);
    }

    private String preview(ServerRule r) {
        if (r.detect == ServerRule.Detect.OFF) return "Lobby check is off (reconnecting still works).";
        if (!onThisServer(r)) return "Join this server to test your lobby words here.";
        if (r.detect == ServerRule.Detect.CHAT_LINE)
            return "Matches any chat line from the server, e.g. \"Welcome to the lobby\".";
        String now = ReconnectController.currentText(minecraft, r.detect);
        now = ReconnectLogic.stripFormatting(now == null ? "" : now).replace('\n', ' ');
        boolean m = ReconnectLogic.matches(r.pattern, now);
        String shown = now.length() > 40 ? now.substring(0, 39) + "…" : now;
        return "Right now: \"" + shown + "\" → " + (m ? "✔ lobby" : "not the lobby");
    }

    private int previewColor(ServerRule r) {
        if (r.detect == ServerRule.Detect.OFF || r.detect == ServerRule.Detect.CHAT_LINE || !onThisServer(r)) return GREY;
        String now = ReconnectController.currentText(minecraft, r.detect);
        return ReconnectLogic.matches(r.pattern, ReconnectLogic.stripFormatting(now)) ? GREEN : WHITE;
    }
}
