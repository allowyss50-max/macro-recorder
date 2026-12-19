package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.action.MacroAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Human text for actions, both ways. {@link #format} gives a line {@link #parse} reads back, so
 * an action can be edited as text in the editor's command box:
 * <pre>
 * move X Y Z                      place BLOCK X Y Z [FACE]      break BLOCK|* X Y Z
 * use ITEM|- X Y Z [FACE]         useitem ITEM                  cmd COMMAND…   tp COMMAND…
 * click SLOT BUTTON TYPE ITEM|- TITLE…                          wait TICKS
 * </pre>
 * Positions are relative to the segment start. "minecraft:" may be left out.
 */
public final class ActionText {
    private ActionText() {}

    static String shortId(String id) {
        if (id == null || id.isEmpty()) return "-";
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    static String pos(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    static String face(Direction d) {
        return d == null ? "" : " " + d.name().toLowerCase(Locale.ROOT);
    }

    /** RawInput made only of key-less frames = a wait (project convention). */
    public static boolean isWait(MacroAction a) {
        if (!(a instanceof MacroAction.RawInput r) || r.frames() == null || r.frames().isEmpty()) return false;
        for (Frame f : r.frames()) if (f.down().length != 0 || f.clicks().length != 0) return false;
        return true;
    }

    /** Short label for the list. */
    public static String describe(MacroAction a) {
        if (isWait(a)) return String.format(Locale.ROOT, "Wait %.1f s", ((MacroAction.RawInput) a).frames().size() / 20.0);
        return switch (a) {
            case MacroAction.MoveTo m -> "Walk to " + pos(m.rel());
            case MacroAction.PlaceBlock b -> "Place " + shortId(b.blockId()) + " @ " + pos(b.rel());
            case MacroAction.BreakBlock b -> "Break " + ("*".equals(b.blockId()) ? "any" : shortId(b.blockId())) + " @ " + pos(b.rel());
            case MacroAction.UseOnBlock u -> "Use " + (u.itemId() == null || u.itemId().isEmpty() ? "hand" : shortId(u.itemId())) + " on " + pos(u.rel());
            case MacroAction.UseItem u -> "Use item " + shortId(u.itemId());
            case MacroAction.Command c -> (c.teleports() ? "Teleport /" : "Command /") + c.command();
            case MacroAction.GuiClick g -> "Click slot " + g.slot() + (g.title() == null || g.title().isEmpty() ? "" : " in \"" + g.title() + "\"");
            case MacroAction.RawInput r -> String.format(Locale.ROOT, "Raw input %.1f s", (r.frames() == null ? 0 : r.frames().size()) / 20.0);
        };
    }

    /** Editable line, or null for raw input (not editable as text). */
    public static String format(MacroAction a) {
        if (isWait(a)) return "wait " + ((MacroAction.RawInput) a).frames().size();
        return switch (a) {
            case MacroAction.MoveTo m -> "move " + pos(m.rel());
            case MacroAction.PlaceBlock b -> "place " + shortId(b.blockId()) + " " + pos(b.rel()) + face(b.face());
            case MacroAction.BreakBlock b -> "break " + ("*".equals(b.blockId()) ? "*" : shortId(b.blockId())) + " " + pos(b.rel());
            case MacroAction.UseOnBlock u -> "use " + shortId(u.itemId()) + " " + pos(u.rel()) + face(u.face());
            case MacroAction.UseItem u -> "useitem " + shortId(u.itemId());
            case MacroAction.Command c -> (c.teleports() ? "tp " : "cmd ") + c.command();
            case MacroAction.GuiClick g -> "click " + g.slot() + " " + g.button() + " " + (g.clickType() == null || g.clickType().isEmpty() ? "PICKUP" : g.clickType())
                    + " " + shortId(g.expectedItemId()) + (g.title() == null || g.title().isEmpty() ? "" : " " + g.title());
            case MacroAction.RawInput r -> null;
        };
    }

    /**
     * Parses a line into an action. Wait lines need a template, so they return null here;
     * use {@link #waitTicks} for them. Throws IllegalArgumentException with a readable message.
     */
    public static MacroAction parse(String line, int tick) {
        String[] t = line.trim().split("\\s+");
        if (t.length == 0 || t[0].isEmpty()) throw new IllegalArgumentException("Empty action");
        String k = t[0].toLowerCase(Locale.ROOT);
        return switch (k) {
            case "move", "walk" -> {
                need(t, 4, "move X Y Z");
                yield new MacroAction.MoveTo(tick, pos(t, 1));
            }
            case "place" -> {
                need(t, 5, "place BLOCK X Y Z [FACE]");
                yield new MacroAction.PlaceBlock(tick, pos(t, 2), ProgramEdits.id(t[1]), t.length > 5 ? dir(t[5]) : null);
            }
            case "break" -> {
                need(t, 5, "break BLOCK|* X Y Z");
                yield new MacroAction.BreakBlock(tick, pos(t, 2), ProgramEdits.id(t[1]));
            }
            case "use" -> {
                need(t, 5, "use ITEM|- X Y Z [FACE]");
                yield new MacroAction.UseOnBlock(tick, pos(t, 2), t.length > 5 ? dir(t[5]) : null, item(t[1]));
            }
            case "useitem" -> {
                need(t, 2, "useitem ITEM");
                yield new MacroAction.UseItem(tick, item(t[1]));
            }
            case "cmd", "tp" -> {
                String rest = line.trim().substring(t[0].length()).trim();
                if (rest.startsWith("/")) rest = rest.substring(1);
                if (rest.isEmpty()) throw new IllegalArgumentException("Usage: " + k + " COMMAND");
                yield new MacroAction.Command(tick, rest, k.equals("tp"));
            }
            case "click" -> {
                need(t, 5, "click SLOT BUTTON TYPE ITEM|- [TITLE]");
                String title = t.length > 5 ? String.join(" ", Arrays.copyOfRange(t, 5, t.length)) : "";
                yield new MacroAction.GuiClick(tick, title, num(t[1]), num(t[2]), t[3].toUpperCase(Locale.ROOT), item(t[4]));
            }
            case "wait" -> null;
            default -> throw new IllegalArgumentException("Unknown action \"" + t[0] + "\" (move, place, break, use, useitem, cmd, tp, click, wait)");
        };
    }

    /** Ticks of a "wait N" / "wait Ns" line, or -1 if it isn't one. */
    public static int waitTicks(String line) {
        String[] t = line.trim().split("\\s+");
        if (t.length != 2 || !t[0].equalsIgnoreCase("wait")) return -1;
        String v = t[1].toLowerCase(Locale.ROOT);
        try {
            if (v.endsWith("s")) return (int) Math.round(Double.parseDouble(v.substring(0, v.length() - 1)) * 20);
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Usage: wait TICKS or wait 2.5s");
        }
    }

    private static void need(String[] t, int n, String usage) {
        if (t.length < n) throw new IllegalArgumentException("Usage: " + usage);
    }

    static int num(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("\"" + s + "\" is not a whole number");
        }
    }

    private static BlockPos pos(String[] t, int i) {
        return new BlockPos(num(t[i]), num(t[i + 1]), num(t[i + 2]));
    }

    private static String item(String s) {
        return s.equals("-") ? "" : ProgramEdits.id(s);
    }

    static Direction dir(String s) {
        for (Direction d : Direction.values()) if (d.name().equalsIgnoreCase(s)) return d;
        throw new IllegalArgumentException("Face must be one of " + List.of("up", "down", "north", "south", "east", "west"));
    }
}
