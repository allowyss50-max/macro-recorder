package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.action.MacroProgram;

import java.util.List;

/** V4. Ordered queue of programs; the executor pulls the next one when the current finishes. Persisted. */
public interface TaskQueue {
    void add(MacroProgram program);
    List<MacroProgram> list();
    void remove(int index);
    void move(int from, int to);
    /** Removes and returns the head, or null if empty. */
    MacroProgram poll();
}
