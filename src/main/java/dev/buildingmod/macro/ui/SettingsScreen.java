package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.config.ConfigInit;
import dev.buildingmod.macro.config.SettingsStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Main screen of the mod (tap P, or Mod Menu's config button). The first tab, "Tools", has one
 * big button per screen of the mod. The other tabs group the settings (every field of api.Settings;
 * a new field shows up automatically on the last tab). Done (or Esc) saves, Cancel throws changes away.
 */
public class SettingsScreen extends Screen {
    private record Info(String label, String tip) {}

    private static final Map<String, Info> INFO = Map.ofEntries(
            Map.entry("repetitions", new Info("Repeat recordings",
                    "How many times a new recording runs when you play it. You can change it per recording in My recordings.")),
            Map.entry("stuckTimeoutSeconds", new Info("Give up when stuck after (seconds)",
                    "If the player can't move on for this many seconds, the task stops and tells you why.")),
            Map.entry("showBaritoneVisuals", new Info("Show the walking path",
                    "Draw the path the player is going to walk (needs Baritone).")),
            Map.entry("homeMaxDistance", new Info("Use a home if it's closer than (blocks)",
                    "When a spot is far away, the player teleports to a home that is at most this many blocks from it.")),
            Map.entry("autoEat", new Info("Eat when hungry",
                    "Eats food from your inventory when the hunger bar gets low.")),
            Map.entry("autoEatAtFood", new Info("Start eating at food (0-20)",
                    "20 is a full hunger bar. 12 means: eat when 4 drumsticks are gone.")),
            Map.entry("autoFight", new Info("Fight mobs that attack",
                    "Fights back when a mob attacks you, then carries on with the task.")),
            Map.entry("disconnectBelowOneHeart", new Info("Leave the world below 1 heart",
                    "Safety: leaves the world before you die, and tells you why.")),
            Map.entry("toolUpkeep", new Info("Keep tools in good shape",
                    "Swaps a tool before it breaks and gets a new one from your item sources.")),
            Map.entry("minToolDurabilityPercent", new Info("Swap tools below (%)",
                    "A tool with less durability left than this gets swapped.")),
            Map.entry("autoCraft", new Info("Craft missing items",
                    "When an item runs out and no chest or shop has it, try to craft it (needs a crafting table nearby).")),
            Map.entry("shopSpendLimit", new Info("Max money for /shop (0 = never buy)",
                    "The most money the mod may spend in total on /shop. 0 means it never buys anything.")),
            Map.entry("balanceScoreboardHint", new Info("Scoreboard line with your money",
                    "A word from the scoreboard line that shows your money, e.g. Balance. Leave empty if unsure.")),
            Map.entry("autoReconnect", new Info("Reconnect when kicked",
                    "If you lose connection to a server, join again and carry on.")),
            Map.entry("reconnectDelaySeconds", new Info("Wait before reconnecting (seconds)",
                    "How long to wait before the first try. Each next try waits twice as long.")),
            Map.entry("timelineReplay", new Info("Play exactly like I recorded",
                    "Moves, looks and clicks just like your recording, tick by tick. Off: walks to each block by itself (needed to build somewhere else).")),
            Map.entry("coopEnabled", new Info("Team up with my other game windows",
                    "Several Minecraft windows on this computer share one build. Advanced: leave off if unsure.")),
            Map.entry("coopPortBase", new Info("Team-up port (advanced)",
                    "Network port the game windows use to find each other. Only change it if something else uses it.")),
            Map.entry("useSpecialTools", new Info("Use drills and instamine tools",
                    "Uses the tools you set up in Special tools. Drills are only used where nothing important gets broken.")),
            Map.entry("clearAreaFirst", new Info("Clear the area before building",
                    "Before a build starts, break everything in its space that should not be there.")),
            Map.entry("checkBuildAtEnd", new Info("Check the build when done",
                    "When a build is finished, look at every block and tell you if one is wrong or missing.")),
            Map.entry("autoFixBuild", new Info("Fix wrong blocks",
                    "After the check, fix wrong or missing blocks by itself (it tries 2 times).")),
            Map.entry("offerResume", new Info("Offer to continue after a crash",
                    "If the game closes or a build stops by itself, ask next time if you want to continue where it stopped.")));

    private static final String[] TAB_NAMES = {"★ Tools", "▶ Running", "⌂ Build", "❤ Safety", "⚒ Items", "☁ Online", "⌨ Keys"};
    private static final String[] TAB_TIPS = {
            "Buttons that open every part of the mod.",
            "How recordings play: repeats, walking, homes.",
            "Building: clearing the area, checking and fixing, drills, continuing after a crash.",
            "Keep the player alive: eating, fighting, leaving at low health.",
            "Tools, crafting and buying from /shop.",
            "Servers: reconnecting and teaming up with other windows.",
            "Change every key of the mod: the main key (P) and P + a letter for each action."};
    private static final List<List<String>> TAB_FIELDS = List.of(
            List.of(),
            List.of("timelineReplay", "repetitions", "stuckTimeoutSeconds", "showBaritoneVisuals", "homeMaxDistance"),
            List.of("clearAreaFirst", "checkBuildAtEnd", "autoFixBuild", "useSpecialTools", "offerResume"),
            List.of("autoEat", "autoEatAtFood", "autoFight", "disconnectBelowOneHeart"),
            List.of("toolUpkeep", "minToolDurabilityPercent", "autoCraft", "shopSpendLimit", "balanceScoreboardHint"),
            List.of("autoReconnect", "reconnectDelaySeconds", "coopEnabled", "coopPortBase"),
            List.of());
    /** Tab with the key buttons (no setting fields). */
    public static final int KEYS_TAB = 6;
    /** Fields no tab names go here (the Online tab). */
    private static final int LAST_FIELD_TAB = 5;

    /** Shorter names for the Tools buttons on small screens (the tooltip still explains them). */
    private static final Map<String, String> SHORT = Map.ofEntries(
            Map.entry("☰ My recordings", "Recordings"),
            Map.entry("↔ Reconnect", "Reconnect"),
            Map.entry("⚒ Item sources", "⚒ Sources"),
            Map.entry("✔ Check materials", "✔ Materials"),
            Map.entry("❓ Help & keys", "❓ Help"),
            Map.entry("⇅ Task queue", "⇅ Queue"),
            Map.entry("↻ Continue build", "↻ Continue"),
            Map.entry("≡ Build stats", "≡ Stats"),
            Map.entry("⛏ Special tools", "⛏ Drills"),
            Map.entry("⏰ Start queue later", "⏰ Timer"),
            Map.entry("✔ Check my build", "✔ Check"),
            Map.entry("✂ Build a part", "✂ A part"));

    private static int lastTab;

    private final Screen parent;
    /** Edited but not yet saved values, by field name. Survives tab changes. */
    private final Map<String, String> pending = new LinkedHashMap<>();
    private final Map<String, Integer> labelY = new HashMap<>();
    private final List<Field> fields = SettingsStore.fields();
    private int tab = lastTab;
    private String message = "";
    private int messageColor = Ui.GREY;

    public SettingsScreen(Screen parent) {
        super(Component.literal("Macro Recorder"));
        this.parent = parent;
    }

    /** Opens on a given tab (0 = Tools, 1 = Running, 2 = Build, 3 = Safety, 4 = Items, 5 = Online, 6 = Keys). */
    public static SettingsScreen atTab(Screen parent, int tab) {
        SettingsScreen s = new SettingsScreen(parent);
        s.tab = tab;
        return s;
    }

    /** V1's SchematicInit.openScreen(Minecraft), only if that module is in this build. */
    private static java.lang.reflect.Method schematicsOpener() {
        try {
            return Class.forName("dev.buildingmod.macro.schematic.SchematicInit")
                    .getMethod("openScreen", net.minecraft.client.Minecraft.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    static String label(Field f) {
        Info i = INFO.get(f.getName());
        return i != null ? i.label() : Ui.humanize(f.getName());
    }

    private static String tipOf(Field f) {
        Info i = INFO.get(f.getName());
        return i != null ? i.tip() : "";
    }

    /** Fields on a tab; fields no tab names go on the last tab so they are never hidden. */
    private List<Field> fieldsOn(int t) {
        List<Field> out = new ArrayList<>();
        for (Field f : fields) {
            int on = LAST_FIELD_TAB;
            for (int i = 1; i <= LAST_FIELD_TAB; i++) if (TAB_FIELDS.get(i).contains(f.getName())) on = i;
            if (on == t) out.add(f);
        }
        return out;
    }

    private void show(String text, int color) {
        message = text;
        messageColor = color;
    }

    @Override
    protected void init() {
        labelY.clear();
        int cx = width / 2;
        tab = Math.max(0, Math.min(tab, TAB_NAMES.length - 1));

        // tab bar
        Ui.Cols tc = Ui.cols(8, width - 16, TAB_NAMES.length, 76, 2);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            int t = i;
            String name = tc.w() < 60 ? TAB_NAMES[i].substring(2) : TAB_NAMES[i];
            Button b = addRenderableWidget(Ui.button(name, tc.x(i), Ui.HEADER + 6, tc.w(), TAB_TIPS[i],
                    btn -> {
                        tab = t;
                        lastTab = t;
                        rebuildWidgets();
                    }));
            b.active = i != tab;
        }

        int top = Ui.HEADER + 36;
        if (tab == 0) {
            buildTools(cx, top);
        } else if (tab == KEYS_TAB) {
            buildKeys(top);
        } else {
            int y = top;
            for (Field f : fieldsOn(tab)) {
                String current = pending.getOrDefault(f.getName(), currentValue(f));
                labelY.put(f.getName(), y);
                if (f.getType() == boolean.class) {
                    CycleButton<Boolean> c = CycleButton.onOffBuilder(Boolean.parseBoolean(current)).displayOnlyValue()
                            .create(controlX(), y, 120, 20, Component.literal(label(f)),
                                    (btn, v) -> pending.put(f.getName(), v.toString()));
                    addRenderableWidget(Ui.tip(c, tipOf(f)));
                } else {
                    EditBox box = new EditBox(font, controlX() + 1, y + 1, 118, 18, Component.literal(label(f)));
                    box.setMaxLength(128);
                    box.setValue(current);
                    box.setResponder(v -> pending.put(f.getName(), v));
                    addRenderableWidget(Ui.tip(box, tipOf(f)));
                }
                y += Ui.ROW;
            }
        }

        int by = Ui.footerY(height);
        Ui.Cols fc = Ui.cols(width, 2, 150);
        addRenderableWidget(Ui.button("✔ Done", fc.x(0), by, fc.w(), "Save your changes and close.", b -> {
            if (apply()) close();
        }));
        addRenderableWidget(Ui.button("Cancel", fc.x(1), by, fc.w(), "Close without saving changes.", b -> {
            pending.clear();
            close();
        }));
    }

    private void buildTools(int cx, int top) {
        java.lang.reflect.Method schematics = schematicsOpener();
        Object[][] tools = {
                {"☰ My recordings", "See, play, rename, export and delete your saved recordings.",
                        (Runnable) () -> minecraft.gui.setScreen(new LibraryScreen(this))},
                {"⌂ Homes", "Your saved homes: teleport spots the mod can use to travel faster.",
                        (Runnable) () -> minecraft.gui.setScreen(new HomesScreen(this))},
                {"♦ Schematics", "Load a Litematica .litematic file and build it.",
                        (Runnable) () -> {
                            if (schematics == null) {
                                show("Schematics are not part of this version.", Ui.RED);
                                return;
                            }
                            try {
                                schematics.invoke(null, minecraft);
                            } catch (ReflectiveOperationException e) {
                                show("Could not open schematics: " + e.getCause(), Ui.RED);
                            }
                        }},
                {"⇅ Task queue", "A to-do list: recordings that run one after another.",
                        (Runnable) () -> dev.buildingmod.macro.queue.QueueInit.openScreen(minecraft)},
                {"✎ Editor", "Change the selected recording step by step: move, repeat, mirror, replace blocks.",
                        (Runnable) () -> dev.buildingmod.macro.editor.EditorInit.open(minecraft)},
                {"⚒ Item sources", "Tell the mod where to get more of an item: a chest or /shop.",
                        (Runnable) () -> minecraft.gui.setScreen(new ItemSourcesScreen(this))},
                {"✔ Check materials", "Before you start: see which items you have and which are missing.",
                        (Runnable) () -> minecraft.gui.setScreen(new DryRunScreen(this))},
                {"↔ Reconnect", "When a server kicks you or sends you to a lobby.",
                        (Runnable) () -> minecraft.gui.setScreen(new dev.buildingmod.macro.reconnect.ReconnectScreen(this))},
                {"❓ Help & keys", "Show the welcome screen with every key again.",
                        (Runnable) () -> minecraft.gui.setScreen(new WelcomeScreen(this))},
        };
        List<Object[]> all = new ArrayList<>(List.of(tools));
        // v4 modules add their own buttons (V4Services.toolButtons).
        for (dev.buildingmod.macro.api.v4.ToolButton tb : dev.buildingmod.macro.api.v4.V4Services.toolButtons) {
            all.add(new Object[]{tb.label(), tb.tip(), (Runnable) () -> {
                try {
                    minecraft.gui.setScreen(tb.open().apply(this));
                } catch (RuntimeException | LinkageError e) {
                    show("Could not open " + tb.label() + ": " + e.getMessage(), Ui.RED);
                }
            }});
        }
        int cols = all.size() > 12 ? 4 : 3;
        int gap = 6;
        int bw = Math.min(120, (width - 20 - (cols - 1) * gap) / cols);
        int rowH = 24;
        int x0 = cx - (cols * bw + (cols - 1) * gap) / 2;
        for (int i = 0; i < all.size(); i++) {
            Object[] t = all.get(i);
            Runnable r = (Runnable) t[2];
            String label = bw < 96 ? SHORT.getOrDefault((String) t[0], (String) t[0]) : (String) t[0];
            addRenderableWidget(Ui.button(label, x0 + (i % cols) * (bw + gap),
                    top + (i / cols) * rowH, bw, (String) t[1], b -> r.run()));
        }
        toolRows = (all.size() + cols - 1) / cols;
    }

    // ---- ⌨ Keys tab -------------------------------------------------------------------------

    private static final Map<String, String> KEY_LABELS = Map.ofEntries(
            Map.entry(dev.buildingmod.macro.keys.ComboKeys.SETTINGS, "⚙ Main key (tap: settings)"),
            Map.entry("key.macrorecorder.record", "● Record / stop"),
            Map.entry("key.macrorecorder.play", "▶ Play / stop"),
            Map.entry("key.macrorecorder.loop", "↻ Loop on / off"),
            Map.entry("key.macrorecorder.pause", "⏸ Pause / continue"),
            Map.entry("key.macrorecorder.stop", "■ STOP everything"),
            Map.entry("key.macrorecorder.record_home", "⌂ Save a home"),
            Map.entry("key.macrorecorder.open_queue", "⇅ Task queue"),
            Map.entry("key.macrorecorder.schematic", "▦ Schematics"),
            Map.entry("key.macrorecorder.editor.open", "✎ Editor"),
            Map.entry("key.macrorecorder.preview.toggle", "◎ Preview on / off"),
            Map.entry("key.macrorecorder.reconnect_rules", "↔ Reconnect rules"),
            Map.entry("key.macrorecorder.wand.forward", "Stick: build forward"),
            Map.entry("key.macrorecorder.wand.back", "Stick: build back"),
            Map.entry("key.macrorecorder.wand.left", "Stick: build left"),
            Map.entry("key.macrorecorder.wand.right", "Stick: build right"),
            Map.entry("key.macrorecorder.wand.up", "Stick: build up"),
            Map.entry("key.macrorecorder.wand.down", "Stick: build down"),
            Map.entry("key.macrorecorder.wand.reset", "Stick: put build back"));

    private static int keysPage;
    /** Mapping whose key is being changed (waits for a key press), or null. */
    private String waitingFor;
    /** Label positions on the Keys tab: mapping -> {x, y, maxWidth}. */
    private final Map<String, int[]> keyLabels = new LinkedHashMap<>();

    private static List<String> keyRows() {
        List<String> rows = new ArrayList<>();
        rows.add(dev.buildingmod.macro.keys.ComboKeys.SETTINGS);
        for (dev.buildingmod.macro.keys.ComboKeys.Action a : dev.buildingmod.macro.keys.ComboKeys.ACTIONS) rows.add(a.mapping());
        rows.addAll(dev.buildingmod.macro.keys.ComboKeys.DIRECT);
        return rows;
    }

    private static String keyLabel(String mapping) {
        String l = KEY_LABELS.get(mapping);
        return l != null ? l : Component.translatable(mapping).getString();
    }

    private void buildKeys(int top) {
        keyLabels.clear();
        List<String> rows = keyRows();
        int rowH = 22;
        int bottom = height - Ui.FOOTER - 30 - rowH; // leave room for page buttons + message
        int perCol = Math.max(1, (bottom - top) / rowH);
        int cols = 2;
        int perPage = perCol * cols;
        int pages = (rows.size() + perPage - 1) / perPage;
        keysPage = Math.max(0, Math.min(keysPage, pages - 1));
        int w = rowW();
        int left = rowLeft();
        int gap = 8;
        int colW = (w - gap) / cols;
        int bw = Math.min(70, colW / 2);
        int start = keysPage * perPage;
        for (int i = start; i < Math.min(rows.size(), start + perPage); i++) {
            String m = rows.get(i);
            int idx = i - start;
            int x = left + (idx / perCol) * (colW + gap);
            int y = top + (idx % perCol) * rowH;
            keyLabels.put(m, new int[]{x, y, colW - bw - 8});
            boolean combo = dev.buildingmod.macro.keys.ComboKeys.isAction(m);
            boolean main = m.equals(dev.buildingmod.macro.keys.ComboKeys.SETTINGS);
            String shown = m.equals(waitingFor) ? "> press <" : Ui.key(m);
            String tip = main ? "The key every combo starts with. Tap it alone to open these settings. Click, then press a new key."
                    : combo ? "Hold the main key and press this key. Click, then press a new key "
                    + "(Backspace = no key, Esc = keep it). Saved right away."
                    : "Works alone while you hold a stick and move a build. Click, then press a new key "
                    + "(Backspace = no key, Esc = keep it).";
            addRenderableWidget(Ui.button(shown, x + colW - bw, y, bw, tip, b -> startWaiting(m)));
        }
        int py = top + perCol * rowH + 2;
        if (pages > 1) {
            addRenderableWidget(Ui.button("◀", left, py, 20, "Previous keys", b -> {
                keysPage = (keysPage + pages - 1) % pages;
                rebuildWidgets();
            }));
            addRenderableWidget(Ui.button("▶", left + 100, py, 20, "More keys", b -> {
                keysPage = (keysPage + 1) % pages;
                rebuildWidgets();
            }));
        }
        keysPages = pages;
        keysPagesY = py;
        addRenderableWidget(Ui.button("↺ Default keys", left + w - 100, py, 100,
                "Put every key back: P = settings, P+R record, P+S play, P+L loop, P+Space pause, P+X stop...",
                b -> {
                    dev.buildingmod.macro.keys.ComboKeys.resetDefaults();
                    dev.buildingmod.macro.keys.ComboKeys.resetDirect();
                    dev.buildingmod.macro.keys.ComboKeys.save();
                    show("All keys are back to the defaults.", Ui.GREEN);
                    rebuildWidgets();
                }));
    }

    private int keysPages = 1;
    private int keysPagesY;

    private void startWaiting(String mapping) {
        waitingFor = mapping;
        show("Press the new key for \"" + keyLabel(mapping) + "\" (Esc = keep the old one).", Ui.GOLD);
        rebuildWidgets();
        dev.buildingmod.macro.keys.ComboKeys.captureNext(k -> minecraft.execute(() -> keyChosen(mapping, k)));
    }

    private void keyChosen(String mapping, int key) {
        waitingFor = null;
        int none = dev.buildingmod.macro.keys.ComboKeys.NONE;
        boolean clear = key == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_DELETE;
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            show("Nothing changed.", Ui.GREY);
        } else if (mapping.equals(dev.buildingmod.macro.keys.ComboKeys.SETTINGS)) {
            String err = clear ? "The main key can't be empty: it opens these settings."
                    : dev.buildingmod.macro.keys.ComboKeys.setPrefix(key);
            if (err != null) show(err, Ui.RED);
            else show("Main key is now " + dev.buildingmod.macro.keys.ComboKeys.keyName(key) + ".", Ui.GREEN);
        } else if (dev.buildingmod.macro.keys.ComboKeys.isAction(mapping)) {
            if (key == dev.buildingmod.macro.keys.ComboKeys.prefix()) {
                show("That is the main key. Pick another key for the second part.", Ui.RED);
            } else {
                String swapped = dev.buildingmod.macro.keys.ComboKeys.setCombo(mapping, clear ? none : key);
                show(keyLabel(mapping) + ": " + Ui.key(mapping)
                        + (swapped == null ? "" : ". " + keyLabel(swapped) + " took the old key: " + Ui.key(swapped)) + ".",
                        Ui.GREEN);
            }
        } else {
            dev.buildingmod.macro.keys.ComboKeys.setDirect(mapping, clear ? none : key);
            show(keyLabel(mapping) + ": " + Ui.key(mapping) + ".", Ui.GREEN);
        }
        if (!dev.buildingmod.macro.keys.ComboKeys.save()) {
            show("Could not save keys.json. The new key works until you quit the game.", Ui.RED);
        }
        rebuildWidgets();
    }

    @Override
    public void removed() {
        if (waitingFor != null) dev.buildingmod.macro.keys.ComboKeys.captureNext(null);
        waitingFor = null;
        super.removed();
    }

    private int rowW() {
        return Ui.contentW(width, 380);
    }

    private int rowLeft() {
        return Ui.left(width, rowW());
    }

    /** x of the on/off button or text box of a setting row (right side of the row). */
    private int controlX() {
        return rowLeft() + rowW() - 124;
    }

    /** Rows of tool buttons on the Tools tab (for the key hint under them). */
    private int toolRows = 3;

    private static String currentValue(Field f) {
        try {
            Object v = f.get(null);
            return v == null ? "" : v.toString();
        } catch (IllegalAccessException e) {
            return "";
        }
    }

    /** Applies all pending values; on a bad value shows an error, jumps to its tab and stays open. */
    private boolean apply() {
        // Check every value first: one bad number must not leave the other changes half applied
        // (Cancel after the red message would then keep them in the running game).
        for (Field f : fields) {
            String v = pending.get(f.getName());
            if (v == null) continue;
            try {
                SettingsStore.check(f, v);
            } catch (RuntimeException e) {
                String expected = f.getType() == int.class ? "a whole number, like 5"
                        : f.getType() == double.class ? "a number, like 2.5" : "a valid value";
                show("\"" + label(f) + "\" must be " + expected + ". You typed: " + v, Ui.RED);
                for (int t = 1; t < TAB_NAMES.length; t++) if (fieldsOn(t).contains(f)) tab = t;
                rebuildWidgets();
                return false;
            }
        }
        for (Field f : fields) {
            String v = pending.get(f.getName());
            if (v == null) continue;
            try {
                SettingsStore.setFromString(f, v);
            } catch (RuntimeException | IllegalAccessException e) {
                show("Could not set \"" + label(f) + "\": " + e.getMessage(), Ui.RED);
                return false;
            }
        }
        pending.clear();
        if (!ConfigInit.saveSettings()) {
            show("Could not save the settings file. Your changes work until you quit the game.", Ui.RED);
            return false;
        }
        return true;
    }

    private void close() {
        minecraft.gui.setScreen(parent);
    }

    /** Esc saves like Done (like Minecraft's own options); if a value is wrong the screen stays open. */
    @Override
    public void onClose() {
        if (apply()) close();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(g, mouseX, mouseY, partialTick);
        Ui.frame(g, width, height);
        int cx = width / 2;
        if (tab != 0 && !labelY.isEmpty()) {
            int i = 0;
            for (Field f : fieldsOn(tab)) {
                Integer y = labelY.get(f.getName());
                if (y != null) Ui.row(g, rowLeft(), y - 2, rowLeft() + rowW(), y + 22, i++, false);
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        Ui.title(g, font, width, "⚙", "Macro Recorder",
                tab == 0 ? "Pick a tool. Hover a button to see what it does."
                        : "Hold your mouse over a setting to learn more.");
        for (Field f : fields) {
            Integer y = labelY.get(f.getName());
            if (y == null) continue;
            String lbl = Ui.fit(font, label(f), controlX() - rowLeft() - 12);
            boolean changed = pending.containsKey(f.getName()) && !pending.get(f.getName()).equals(currentValue(f));
            g.text(font, lbl, rowLeft() + 6, y + 6, changed ? Ui.GOLD : Ui.WHITE);
        }
        if (tab == KEYS_TAB) {
            for (Map.Entry<String, int[]> e : keyLabels.entrySet()) {
                int[] p = e.getValue();
                g.text(font, Ui.fit(font, keyLabel(e.getKey()), p[2]), p[0] + 2, p[1] + 6,
                        e.getKey().equals(waitingFor) ? Ui.GOLD : Ui.WHITE);
            }
            if (keysPages > 1) Ui.pageLabel(g, font, keysPage, keysPages, rowLeft() + 60, keysPagesY + 6);
        }
        if (tab == 0) {
            g.centeredText(font, "Tap " + Ui.key("key.macrorecorder.settings") + ": settings · " + Ui.key("key.macrorecorder.record") + " record · "
                    + Ui.key("key.macrorecorder.play") + " play · " + Ui.key("key.macrorecorder.stop") + " stop",
                    cx, Ui.HEADER + 36 + toolRows * 24 + 4, Ui.GREY);
        } else if (!pending.isEmpty()) {
            g.centeredText(font, "Gold = changed, not saved yet. Press Done to save.", cx, height - Ui.FOOTER - 12, Ui.GOLD);
        }
        Ui.message(g, font, message, messageColor, cx, height - Ui.FOOTER - 26, width - 20);
    }
}
