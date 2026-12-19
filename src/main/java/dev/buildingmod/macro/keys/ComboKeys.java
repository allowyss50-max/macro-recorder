package dev.buildingmod.macro.keys;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.mixin.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The mod's keys (Alex 2026-12-14): one main key (P) and P + another key for everything else.
 *
 * <ul>
 *   <li>Tap P alone (press and let go without pressing anything else): opens the settings.</li>
 *   <li>Hold P and press R / S / ...: runs that action. P then does NOT open the settings, and the
 *       second key does not reach Minecraft (P+S does not walk back, P+E does not open the inventory).</li>
 * </ul>
 *
 * Every action is still a normal Minecraft KeyMapping (unbound by default, so it can also get a
 * direct key in Options → Controls); a combo just "clicks" that mapping, so the modules that read
 * the mapping need no change. The main key and every combo letter are changed in the mod's own
 * settings (tab "⌨ Keys") and saved in config/macrorecorder/keys.json.
 * Keys only work in game with no screen open, so typing in chat or a text box never triggers them.
 */
public final class ComboKeys {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String SETTINGS = "key.macrorecorder.settings";
    public static final int DEFAULT_PREFIX = InputConstants.KEY_P;
    public static final int NONE = -1;

    /** A P+key action: the KeyMapping it clicks and its default second key. */
    public record Action(String mapping, int defaultKey) {}

    public static final List<Action> ACTIONS = List.of(
            new Action("key.macrorecorder.record", InputConstants.KEY_R),
            new Action("key.macrorecorder.play", InputConstants.KEY_S),
            new Action("key.macrorecorder.loop", InputConstants.KEY_L),
            new Action("key.macrorecorder.pause", InputConstants.KEY_SPACE),
            new Action("key.macrorecorder.stop", InputConstants.KEY_X),
            new Action("key.macrorecorder.record_home", InputConstants.KEY_H),
            new Action("key.macrorecorder.open_queue", InputConstants.KEY_Q),
            new Action("key.macrorecorder.schematic", InputConstants.KEY_B),
            new Action("key.macrorecorder.editor.open", InputConstants.KEY_E),
            new Action("key.macrorecorder.preview.toggle", InputConstants.KEY_V),
            new Action("key.macrorecorder.reconnect_rules", InputConstants.KEY_C));

    /** Keys that work alone (no P), only while moving a build with the stick. Plain KeyMappings. */
    public static final List<String> DIRECT = List.of(
            "key.macrorecorder.wand.forward", "key.macrorecorder.wand.back",
            "key.macrorecorder.wand.left", "key.macrorecorder.wand.right",
            "key.macrorecorder.wand.up", "key.macrorecorder.wand.down",
            "key.macrorecorder.wand.reset");

    private static int prefix = DEFAULT_PREFIX;
    private static final Map<String, Integer> combos = new LinkedHashMap<>();

    /** P is held down right now (pressed in game). */
    private static boolean held;
    /** Something else was pressed while P was held, so letting go of P does not open the settings. */
    private static boolean used;
    /** A screen waits for the next key press to change a key; it gets the key instead of the game. */
    private static java.util.function.IntConsumer capture;

    static {
        resetDefaults();
    }

    private ComboKeys() {}

    public static void resetDefaults() {
        prefix = DEFAULT_PREFIX;
        combos.clear();
        for (Action a : ACTIONS) combos.put(a.mapping(), a.defaultKey());
    }

    public static int prefix() {
        return prefix;
    }

    /** Second key of an action, or {@link #NONE}. */
    public static int combo(String mapping) {
        return combos.getOrDefault(mapping, NONE);
    }

    public static boolean isAction(String mapping) {
        return combos.containsKey(mapping);
    }

    /** Sets the main key. Returns an error text, or null when it worked. */
    public static String setPrefix(int key) {
        if (key == InputConstants.KEY_ESCAPE) return "Esc can't be the main key.";
        if (key == NONE) return "The main key can't be empty: it opens these settings.";
        for (Map.Entry<String, Integer> e : combos.entrySet()) {
            if (e.getValue() == key) {
                e.setValue(prefix); // swap: that action gets the old main key as its letter
                break;
            }
        }
        prefix = key;
        return null;
    }

    /**
     * Sets the second key of an action (NONE = no combo). If another action used that key, it
     * gets this action's old key instead (a swap), so two actions never share a combo.
     * Returns the name of the action that was swapped, or null.
     */
    public static String setCombo(String mapping, int key) {
        if (key == prefix || key == InputConstants.KEY_ESCAPE) return null;
        int old = combo(mapping);
        String swapped = null;
        if (key != NONE) {
            for (Map.Entry<String, Integer> e : combos.entrySet()) {
                if (!e.getKey().equals(mapping) && e.getValue() == key) {
                    e.setValue(old);
                    swapped = e.getKey();
                }
            }
        }
        combos.put(mapping, key);
        return swapped;
    }

    // ---- names --------------------------------------------------------------------------------

    /** "P", "Space", "R"... */
    public static String keyName(int key) {
        if (key == NONE) return "not set";
        try {
            return InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString();
        } catch (RuntimeException e) {
            return "#" + key;
        }
    }

    /** What to press for an action, e.g. "P+R"; for other mappings the bound key or "not set". */
    public static String shortcut(String mapping) {
        if (mapping.equals(SETTINGS)) return keyName(prefix);
        if (isAction(mapping)) {
            int k = combo(mapping);
            if (k != NONE) return keyName(prefix) + "+" + keyName(k);
        }
        KeyMapping m = KeyMapping.get(mapping);
        if (m == null || m.isUnbound()) return "not set";
        return m.getTranslatedKeyMessage().getString();
    }

    // ---- key events (KeyboardHandlerMixin, render thread) --------------------------------------

    /** A screen asks for the next key press (Esc included); it does not reach anything else. */
    public static void captureNext(java.util.function.IntConsumer onKey) {
        capture = onKey;
    }

    public static boolean capturing() {
        return capture != null;
    }

    /**
     * Called for every keyboard event before Minecraft handles it.
     * @param action GLFW: 1 press, 0 release, 2 repeat
     * @return true to swallow the event
     */
    public static boolean onKey(int key, int action) {
        if (capture != null) {
            if (action != 1) return true;
            java.util.function.IntConsumer c = capture;
            capture = null;
            c.accept(key);
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean inGame = mc.player != null && mc.gui.screen() == null;
        if (key == prefix) {
            if (action == 1) {
                if (!inGame) return false;
                held = true;
                used = false;
                return true;
            }
            if (action == 2) return held;
            if (!held) return false;
            held = false;
            // A focus loss (Cmd+Tab) sends a fake release: don't open the settings then.
            if (!used && inGame && mc.isWindowActive()) click(SETTINGS);
            return true;
        }
        if (swallowed.contains(key)) {
            // Second key of a combo: P may already be up, but its repeats must not reach
            // Minecraft (P+S would walk back, P+Q drop items). The release goes through.
            if (action == 0) { swallowed.remove(key); return false; }
            return true;
        }
        if (!held) return false;
        if (action == 0) return false; // let go of keys normally (nothing stays stuck)
        used = true;
        String target = actionFor(key);
        if (target == null) return false; // not a combo: the key works as usual
        if (!inGame) return false; // a screen opened while P is down: let the letter type
        if (action == 1) click(target);
        swallowed.add(key);
        return true;
    }

    /** Combo keys pressed while P was held and not yet released. */
    private static final java.util.Set<Integer> swallowed = new java.util.HashSet<>();

    private static String actionFor(int key) {
        for (Map.Entry<String, Integer> e : combos.entrySet()) {
            if (e.getValue() == key) return e.getKey();
        }
        return null;
    }

    /** Presses a mapping once, like its own key would; the module reads it with consumeClick(). */
    public static void click(String mapping) {
        KeyMapping m = KeyMapping.get(mapping);
        if (m == null) return;
        KeyMappingAccessor a = (KeyMappingAccessor) m;
        a.macrorecorder$setClickCount(a.macrorecorder$getClickCount() + 1);
    }

    // ---- file ---------------------------------------------------------------------------------

    public static Path file() {
        return ConfigPaths.root().resolve("keys.json");
    }

    public static void load() {
        resetDefaults();
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            JsonElement e = JsonParser.parseString(Files.readString(f));
            if (!e.isJsonObject()) return;
            JsonObject o = e.getAsJsonObject();
            if (o.has("prefix")) {
                int p = o.get("prefix").getAsInt();
                if (p > 0 && p != InputConstants.KEY_ESCAPE) prefix = p;
            }
            if (o.has("combos") && o.get("combos").isJsonObject()) {
                for (Map.Entry<String, JsonElement> c : o.getAsJsonObject("combos").entrySet()) {
                    if (!combos.containsKey(c.getKey())) continue;
                    int k = c.getValue().getAsInt();
                    combos.put(c.getKey(), k == prefix ? NONE : k);
                }
            }
        } catch (Exception ex) {
            LOG.warn("Could not read keys.json, using the default keys", ex);
            resetDefaults();
        }
    }

    public static boolean save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("prefix", prefix);
            o.addProperty("prefixName", keyName(prefix));
            JsonObject c = new JsonObject();
            for (Map.Entry<String, Integer> e : combos.entrySet()) c.addProperty(e.getKey(), e.getValue());
            o.add("combos", c);
            Files.createDirectories(file().getParent());
            Path tmp = file().resolveSibling("keys.json.tmp");
            Files.writeString(tmp, GSON.toJson(o));
            Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            LOG.error("Could not save keys.json", e);
            return false;
        }
    }

    /** Sets a direct key (the wand keys) like Options → Controls does, and saves options.txt. */
    public static void setDirect(String mapping, int key) {
        KeyMapping m = KeyMapping.get(mapping);
        if (m == null) return;
        m.setKey(key == NONE ? InputConstants.UNKNOWN : InputConstants.Type.KEYBOARD.getOrCreate(key));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    public static void resetDirect() {
        for (String name : DIRECT) {
            KeyMapping m = KeyMapping.get(name);
            if (m != null) m.setKey(m.getDefaultKey());
        }
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }
}
