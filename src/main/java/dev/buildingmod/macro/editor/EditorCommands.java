package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.world.level.block.Rotation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The editor's command box. Every button runs one of these too, so everything is scriptable and
 * testable. Numbers shown to the player are 1-based. Errors come back as IllegalArgumentException
 * with a readable message.
 */
public final class EditorCommands {
    /** Library access (Services.library in game, a map in tests). */
    public interface Library {
        Optional<MacroProgram> load(String name) throws Exception;
    }

    /** Result of a command: message, and true if it was an error. */
    public record Result(String message, boolean error) {}

    public static final List<String> HELP = List.of(
            "Select: sel A [B] · all · none · seg N · nextseg · prevseg · find TEXT · again",
            "Add (after selection): move/place/break/use/useitem/cmd/tp/click … · wait 40 or wait 2s",
            "Edit: set ACTION · del · up [N] · down [N] · dup · reverse · shift DX DY DZ",
            "Build: repeat TIMES [DX DY DZ] · mirror x|z · rotate 90|180|270 · replace FROM TO [here] · teardown",
            "Segments: split · merge · segdel · segdup · segup · segdown · splice NAME [first]",
            "Clean: trim START END · stripraw [all] · cleanup · Program: reps N · saveas NAME · materials · undo · redo");

    private static final List<String> ACTION_WORDS = List.of("move", "walk", "place", "break", "use", "useitem", "cmd", "tp", "click", "wait");

    private final EditorSession s;
    private final Library library;
    /** Camera used for waits when the segment has no raw frames before the insert point. */
    private float fallbackYaw, fallbackPitch;
    /** Set by "saveas": the new name to save under (the screen saves it). */
    private String saveAs;

    public EditorCommands(EditorSession session, Library library) {
        this.s = session;
        this.library = library;
    }

    public void setCamera(float yaw, float pitch) {
        fallbackYaw = yaw;
        fallbackPitch = pitch;
    }

    /** Name requested by "saveas", consumed once. */
    public String takeSaveAs() {
        String n = saveAs;
        saveAs = null;
        return n;
    }

    public Result run(String line) {
        try {
            return new Result(exec(line.trim()), false);
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return new Result(e.getMessage() == null ? "Can't do that" : e.getMessage(), true);
        } catch (Exception e) {
            return new Result("Failed: " + e.getMessage(), true);
        }
    }

    private String exec(String line) throws Exception {
        if (line.isEmpty()) return "";
        String[] t = line.split("\\s+");
        String cmd = t[0].toLowerCase(Locale.ROOT);
        int seg = s.segment();
        if (ACTION_WORDS.contains(cmd)) return insert(line);
        switch (cmd) {
            case "help", "?":
                return String.join("  |  ", HELP);
            // ---- selection
            case "sel", "select": {
                need(t, 2, "sel A [B]");
                int a = ActionText.num(t[1]) - 1;
                int b = t.length > 2 ? ActionText.num(t[2]) - 1 : a;
                s.select(a, b);
                return "Selected " + span();
            }
            case "goto":
                need(t, 2, "goto N");
                s.select(ActionText.num(t[1]) - 1, ActionText.num(t[1]) - 1);
                return "Selected " + span();
            case "all":
                s.select(0, s.actions().size() - 1);
                return "Selected " + span();
            case "none":
                s.clearSelection();
                return "Selection cleared";
            case "seg":
                need(t, 2, "seg N");
                s.selectSegment(ActionText.num(t[1]) - 1);
                return "Segment " + (s.segment() + 1) + "/" + s.segmentCount();
            case "nextseg":
                s.selectSegment(seg + 1);
                return "Segment " + (s.segment() + 1) + "/" + s.segmentCount();
            case "prevseg":
                s.selectSegment(seg - 1);
                return "Segment " + (s.segment() + 1) + "/" + s.segmentCount();
            case "find", "search": {
                int n = s.find(line.substring(t[0].length()));
                return n == 0 ? "Nothing found" : n + " found, showing 1/" + n + " (again = next)";
            }
            case "again", "n":
                return "Hit " + s.nextHit();
            // ---- single action edits
            case "set": {
                int i = s.requireOne();
                String body = line.substring(t[0].length()).trim();
                MacroAction a = parseOrWait(body, i, true);
                s.apply("Edit action " + (i + 1), p -> ProgramEdits.replace(p, seg, i, a));
                s.select(i, i);
                return "Changed action " + (i + 1);
            }
            case "del", "delete": {
                int[] r = selectionOnly();
                s.apply("Delete " + span(), p -> ProgramEdits.delete(p, seg, r[0], r[1]));
                s.clearSelection();
                return "Deleted " + (r[1] - r[0] + 1) + " action(s)";
            }
            case "up", "down": {
                int[] r = selectionOnly();
                int n = t.length > 1 ? ActionText.num(t[1]) : 1;
                int d = cmd.equals("up") ? -n : n;
                int size = s.actions().size();
                int newFrom = Math.max(0, Math.min(size - (r[1] - r[0] + 1), r[0] + d));
                s.apply("Move " + span(), p -> ProgramEdits.move(p, seg, r[0], r[1], d));
                s.select(newFrom, newFrom + r[1] - r[0]);
                return "Moved to " + span();
            }
            case "dup", "duplicate": {
                int[] r = selectionOnly();
                s.apply("Duplicate " + span(), p -> ProgramEdits.duplicate(p, seg, r[0], r[1]));
                s.select(r[1] + 1, r[1] + 1 + (r[1] - r[0]));
                return "Duplicated; copy selected";
            }
            case "reverse": {
                int[] r = s.range();
                s.apply("Reverse " + span(), p -> ProgramEdits.reverse(p, seg, r[0], r[1]));
                return "Reversed the order";
            }
            case "shift", "offset": {
                need(t, 4, "shift DX DY DZ");
                int[] r = s.range();
                int dx = ActionText.num(t[1]), dy = ActionText.num(t[2]), dz = ActionText.num(t[3]);
                s.apply("Shift " + span(), p -> ProgramEdits.shift(p, seg, r[0], r[1], dx, dy, dz));
                return "Shifted by " + dx + " " + dy + " " + dz;
            }
            // ---- building tools
            case "repeat": {
                need(t, 2, "repeat TIMES [DX DY DZ]");
                int[] r = s.range();
                int times = ActionText.num(t[1]);
                int dx = 0, dy = 0, dz = 0;
                if (t.length >= 5) {
                    dx = ActionText.num(t[2]);
                    dy = ActionText.num(t[3]);
                    dz = ActionText.num(t[4]);
                }
                int fx = dx, fy = dy, fz = dz;
                s.apply("Repeat x" + times, p -> ProgramEdits.repeat(p, seg, r[0], r[1], times, fx, fy, fz));
                return "Now happens " + times + " times" + (dx == 0 && dy == 0 && dz == 0 ? "" : ", each copy " + dx + " " + dy + " " + dz + " further");
            }
            case "mirror": {
                need(t, 2, "mirror x|z");
                ProgramEdits.Axis axis = switch (t[1].toLowerCase(Locale.ROOT)) {
                    case "x" -> ProgramEdits.Axis.X;
                    case "z" -> ProgramEdits.Axis.Z;
                    default -> throw new IllegalArgumentException("Usage: mirror x|z");
                };
                s.apply("Mirror " + axis, p -> ProgramEdits.mirror(p, seg, axis));
                return "Mirrored segment " + (seg + 1) + " along " + axis;
            }
            case "rotate": {
                need(t, 2, "rotate 90|180|270");
                Rotation rot = switch (t[1]) {
                    case "90" -> Rotation.CLOCKWISE_90;
                    case "180" -> Rotation.CLOCKWISE_180;
                    case "270", "-90" -> Rotation.COUNTERCLOCKWISE_90;
                    default -> throw new IllegalArgumentException("Usage: rotate 90|180|270");
                };
                s.apply("Rotate " + t[1], p -> ProgramEdits.rotate(p, seg, rot));
                return "Rotated segment " + (seg + 1) + " " + t[1] + "° clockwise";
            }
            case "replace": {
                need(t, 3, "replace FROM TO [here]");
                boolean here = t.length > 3 && t[3].equalsIgnoreCase("here");
                MacroProgram before = s.program();
                MacroProgram after = ProgramEdits.replaceId(before, here ? seg : -1, t[1], t[2]);
                int n = changed(before, after);
                if (n == 0) return "No " + ProgramEdits.id(t[1]) + " found";
                s.apply("Replace " + t[1] + " → " + t[2], p -> after);
                return "Replaced " + n + " action(s)";
            }
            case "teardown": {
                s.apply("Tear-down segment", p -> ProgramEdits.tearDown(p, seg));
                s.selectSegment(seg + 1);
                return "Added segment " + (seg + 2) + " that breaks what segment " + (seg + 1) + " places";
            }
            // ---- segments
            case "split": {
                int i = s.requireOne();
                s.apply("Split at " + (i + 1), p -> ProgramEdits.split(p, seg, i));
                s.selectSegment(seg + 1);
                return "Split: action " + (i + 1) + " now starts segment " + (seg + 2);
            }
            case "merge":
                s.apply("Merge segments", p -> ProgramEdits.merge(p, seg));
                return "Merged segment " + (seg + 2) + " into " + (seg + 1);
            case "segdel":
                s.apply("Delete segment", p -> ProgramEdits.deleteSegment(p, seg));
                s.selectSegment(Math.min(seg, s.segmentCount() - 1));
                return "Deleted segment " + (seg + 1);
            case "segdup":
                s.apply("Duplicate segment", p -> ProgramEdits.duplicateSegment(p, seg));
                s.selectSegment(seg + 1);
                return "Copied segment " + (seg + 1);
            case "segup", "segdown": {
                int d = cmd.equals("segup") ? -1 : 1;
                if (seg + d < 0 || seg + d >= s.segmentCount()) return "Already at the " + (d < 0 ? "start" : "end");
                s.apply("Move segment", p -> ProgramEdits.moveSegment(p, seg, d));
                s.selectSegment(seg + d);
                return "Segment is now number " + (seg + d + 1);
            }
            case "splice": {
                need(t, 2, "splice NAME [first]");
                boolean first = t.length > 2 && t[t.length - 1].equalsIgnoreCase("first");
                String name = String.join(" ", Arrays.copyOfRange(t, 1, first ? t.length - 1 : t.length));
                if (library == null) throw new IllegalArgumentException("Library not loaded");
                MacroProgram other = library.load(name).orElseThrow(() -> new IllegalArgumentException("No recording named \"" + name + "\""));
                int after = first ? -1 : seg;
                s.apply("Splice " + name, p -> ProgramEdits.splice(p, other, after));
                s.selectSegment(after + 1);
                return "Inserted " + other.segments().size() + " segment(s) from \"" + name + "\"";
            }
            // ---- cleanup
            case "trim": {
                need(t, 3, "trim START END (frames to cut)");
                int i = s.requireOne();
                int a = ActionText.num(t[1]), b = ActionText.num(t[2]);
                s.apply("Trim raw", p -> ProgramEdits.trimRaw(p, seg, i, a, b));
                return "Cut " + a + " frame(s) from the start and " + b + " from the end";
            }
            case "stripraw": {
                boolean all = t.length > 1 && t[1].equalsIgnoreCase("all");
                s.apply("Remove raw input", p -> ProgramEdits.stripRaw(p, all ? -1 : seg));
                return "Removed raw input " + (all ? "everywhere" : "in segment " + (seg + 1));
            }
            case "cleanup": {
                int before = s.actions().size();
                s.apply("Clean up", p -> ProgramEdits.cleanup(p, seg));
                return "Removed " + (before - s.actions().size()) + " useless action(s)";
            }
            // ---- program
            case "reps", "repetitions": {
                need(t, 2, "reps N");
                int n = ActionText.num(t[1]);
                s.apply("Repetitions " + n, p -> ProgramEdits.withRepetitions(p, n));
                return "Runs " + n + " time(s)";
            }
            case "saveas": {
                need(t, 2, "saveas NAME");
                String name = line.substring(t[0].length()).trim();
                s.apply("Save as " + name, p -> ProgramEdits.renamed(p, name));
                saveAs = name;
                return "Saved a copy as \"" + name + "\"";
            }
            case "materials", "stats": {
                Map<String, Integer> m = ProgramEdits.materials(s.program());
                if (m.isEmpty()) return "Places no blocks";
                StringBuilder sb = new StringBuilder("Per run: ");
                m.forEach((k, v) -> sb.append(v).append(' ').append(ActionText.shortId(k)).append(", "));
                sb.setLength(sb.length() - 2);
                if (s.program().repetitions() > 1) sb.append(" (x").append(s.program().repetitions()).append(" runs)");
                return sb.toString();
            }
            case "undo":
                return s.undo();
            case "redo":
                return s.redo();
            default:
                throw new IllegalArgumentException("Unknown command \"" + t[0] + "\" (type help)");
        }
    }

    /** Inserts an action after the selection (or at the end) and selects it. */
    private String insert(String line) {
        int seg = s.segment();
        int at = s.hasSelection() ? s.selTo() + 1 : s.actions().size();
        MacroAction a = parseOrWait(line, at, false);
        s.apply("Add " + ActionText.describe(a), p -> ProgramEdits.insert(p, seg, at, List.of(a)));
        s.select(at, at);
        String msg = "Added " + ActionText.describe(a) + " as action " + (at + 1);
        if (a instanceof MacroAction.Command c && c.teleports() && at + 1 < s.actions().size()) {
            msg += " (tip: split after it so what follows can be moved on its own)";
        }
        return msg;
    }

    private MacroAction parseOrWait(String body, int at, boolean replacing) {
        int ticks = ActionText.waitTicks(body);
        int tick = s.actions().isEmpty() ? 0 : s.actions().get(Math.max(0, Math.min(at, s.actions().size() - 1))).tick();
        if (ticks >= 0) return ProgramEdits.waitAction(s.program(), s.segment(), at, ticks, fallbackYaw, fallbackPitch);
        MacroAction a = ActionText.parse(body, tick);
        if (a == null) throw new IllegalArgumentException("Usage: wait TICKS");
        return a;
    }

    private int[] selectionOnly() {
        if (!s.hasSelection()) throw new IllegalArgumentException("Select action(s) first");
        return new int[]{s.selFrom(), s.selTo()};
    }

    private String span() {
        if (!s.hasSelection()) return "all of segment " + (s.segment() + 1);
        return s.selFrom() == s.selTo() ? "action " + (s.selFrom() + 1) : "actions " + (s.selFrom() + 1) + "-" + (s.selTo() + 1);
    }

    private static void need(String[] t, int n, String usage) {
        if (t.length < n) throw new IllegalArgumentException("Usage: " + usage);
    }

    private static int changed(MacroProgram a, MacroProgram b) {
        int n = 0;
        for (int i = 0; i < a.segments().size(); i++) {
            List<MacroAction> x = a.segments().get(i).actions(), y = b.segments().get(i).actions();
            for (int k = 0; k < x.size(); k++) if (!x.get(k).equals(y.get(k))) n++;
        }
        return n;
    }
}
