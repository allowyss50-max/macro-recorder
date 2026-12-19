package dev.buildingmod.macro.queue;

import dev.buildingmod.macro.api.action.MacroProgram;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** TEST_GUIDE H5/H6: the queue keeps its order, moves and repetitions, and remembers the last task. */
class FileTaskQueueTest {
    @TempDir
    Path dir;

    static MacroProgram program(String name) {
        return new MacroProgram(name, null, List.of(), List.of(), 1);
    }

    static List<String> names(FileTaskQueue q) {
        return q.list().stream().map(MacroProgram::name).toList();
    }

    @Test
    void addMoveRepsAndPollInOrder() throws Exception {
        FileTaskQueue q = new FileTaskQueue(dir.resolve("queue.json"));
        q.add(program("first"));
        q.add(program("second"));
        q.move(0, 1); // ▼ on row 1
        assertEquals(List.of("second", "first"), names(q));
        q.move(1, 0); // ▲ on row 2
        assertEquals(List.of("first", "second"), names(q));
        q.move(0, -1); // ▲ on the top row does nothing
        assertEquals(List.of("first", "second"), names(q));
        q.set(1, dev.buildingmod.macro.config.ProgramCodec.withRepetitions(q.list().get(1), 3));

        // survives a restart
        FileTaskQueue again = new FileTaskQueue(dir.resolve("queue.json"));
        again.load();
        assertEquals(List.of("first", "second"), names(again));
        assertEquals(3, again.list().get(1).repetitions());

        assertEquals("first", again.poll().name());
        assertEquals("first", again.current().name());
        assertEquals("second", again.poll().name());
        assertEquals(0, again.size());
    }

    @Test
    void lastTaskStaysCurrentWhenTheQueueRunsOut() throws Exception {
        FileTaskQueue q = new FileTaskQueue(dir.resolve("queue.json"));
        q.add(program("only"));
        MacroProgram p = q.poll();
        // The executor polls again when "only" finishes: nothing left, but the screen should still be able to
        // say "Last: only ✔ finished" instead of "Nothing is running right now".
        assertNull(q.poll());
        assertSame(p, q.current());
        FileTaskQueue again = new FileTaskQueue(dir.resolve("queue.json"));
        again.load();
        assertEquals("only", again.current().name());
        q.clearCurrent();
        assertNull(q.current());
    }
}
