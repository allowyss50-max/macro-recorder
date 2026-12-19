package dev.buildingmod.macro.editor;

import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Editing state for one program: current segment, selected action range, undo/redo history and
 * search hits. No Minecraft screen code here, so it is unit-testable.
 */
public final class EditorSession {
    static final int MAX_HISTORY = 200;

    private record Snapshot(MacroProgram program, int segment, int selFrom, int selTo, String label) {}

    private MacroProgram program;
    private int segment;
    /** Selected range, inclusive; -1/-1 = nothing selected. */
    private int selFrom = -1, selTo = -1;
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final Deque<Snapshot> redo = new ArrayDeque<>();
    private final List<int[]> hits = new ArrayList<>();
    private int hitIndex = -1;
    private boolean dirty;

    public EditorSession(MacroProgram program) {
        this.program = program;
    }

    public MacroProgram program() { return program; }
    public int segment() { return segment; }
    public int selFrom() { return selFrom; }
    public int selTo() { return selTo; }
    public boolean hasSelection() { return selFrom >= 0; }
    public boolean dirty() { return dirty; }
    public void markSaved() { dirty = false; }
    public int segmentCount() { return program.segments() == null ? 0 : program.segments().size(); }

    public List<MacroAction> actions() {
        if (segmentCount() == 0) return List.of();
        List<MacroAction> a = program.segments().get(segment).actions();
        return a == null ? List.of() : a;
    }

    public boolean isSelected(int i) {
        return selFrom >= 0 && i >= selFrom && i <= selTo;
    }

    // ---- navigation

    public void selectSegment(int s) {
        if (segmentCount() == 0) return;
        segment = Math.floorMod(s, segmentCount());
        clearSelection();
    }

    public void select(int from, int to) {
        int n = actions().size();
        if (n == 0) {
            clearSelection();
            return;
        }
        int a = Math.max(0, Math.min(n - 1, Math.min(from, to)));
        int b = Math.max(0, Math.min(n - 1, Math.max(from, to)));
        selFrom = a;
        selTo = b;
    }

    /** Click on a row: plain = that row, shift = extend from the anchor. */
    public void click(int i, boolean extend) {
        if (extend && selFrom >= 0) select(Math.min(selFrom, i), Math.max(selTo, i));
        else select(i, i);
    }

    public void clearSelection() {
        selFrom = selTo = -1;
    }

    /** Range the next edit works on; whole segment if nothing is selected. */
    int[] range() {
        if (actions().isEmpty()) throw new IllegalArgumentException("This segment has no actions");
        return selFrom >= 0 ? new int[]{selFrom, selTo} : new int[]{0, actions().size() - 1};
    }

    int requireOne() {
        if (selFrom < 0) throw new IllegalArgumentException("Select an action first");
        return selFrom;
    }

    // ---- edits with history

    /** Applies an edit as one undo step. The selection is then set by the caller if needed. */
    public void apply(String label, UnaryOperator<MacroProgram> edit) {
        MacroProgram next = edit.apply(program);
        if (next == program) return;
        undo.push(new Snapshot(program, segment, selFrom, selTo, label));
        while (undo.size() > MAX_HISTORY) undo.removeLast();
        redo.clear();
        program = next;
        dirty = true;
        if (segment >= segmentCount()) segment = Math.max(0, segmentCount() - 1);
        if (selFrom >= actions().size()) clearSelection();
        else if (selTo >= actions().size()) selTo = actions().size() - 1;
        hits.clear();
        hitIndex = -1;
    }

    public String undo() {
        if (undo.isEmpty()) throw new IllegalArgumentException("Nothing to undo");
        Snapshot s = undo.pop();
        redo.push(new Snapshot(program, segment, selFrom, selTo, s.label()));
        restore(s);
        return "Undid: " + s.label();
    }

    public String redo() {
        if (redo.isEmpty()) throw new IllegalArgumentException("Nothing to redo");
        Snapshot s = redo.pop();
        undo.push(new Snapshot(program, segment, selFrom, selTo, s.label()));
        restore(s);
        return "Redid: " + s.label();
    }

    private void restore(Snapshot s) {
        program = s.program();
        segment = Math.min(s.segment(), Math.max(0, segmentCount() - 1));
        selFrom = s.selFrom();
        selTo = s.selTo();
        if (selTo >= actions().size()) clearSelection();
        dirty = true;
    }

    public int undoCount() { return undo.size(); }
    public int redoCount() { return redo.size(); }

    // ---- search

    /** Finds actions whose text contains the query (any segment); jumps to the first. */
    public int find(String query) {
        hits.clear();
        hitIndex = -1;
        String q = query.toLowerCase(Locale.ROOT).trim();
        if (q.isEmpty()) throw new IllegalArgumentException("Usage: find TEXT");
        for (int s = 0; s < segmentCount(); s++) {
            List<MacroAction> a = program.segments().get(s).actions();
            for (int i = 0; i < a.size(); i++) {
                String d = ActionText.describe(a.get(i)).toLowerCase(Locale.ROOT);
                String f = ActionText.format(a.get(i));
                if (d.contains(q) || (f != null && f.toLowerCase(Locale.ROOT).contains(q))) hits.add(new int[]{s, i});
            }
        }
        if (!hits.isEmpty()) nextHit();
        return hits.size();
    }

    /** Jumps to the next search hit (wraps); returns "n/total". */
    public String nextHit() {
        if (hits.isEmpty()) throw new IllegalArgumentException("No search hits (use find TEXT)");
        hitIndex = (hitIndex + 1) % hits.size();
        int[] h = hits.get(hitIndex);
        segment = h[0];
        select(h[1], h[1]);
        return (hitIndex + 1) + "/" + hits.size();
    }
}
