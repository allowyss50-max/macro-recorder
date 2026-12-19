package dev.buildingmod.macro.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.FileMacroLibrary;
import dev.buildingmod.macro.config.ProgramCodec;
import dev.buildingmod.macro.config.ShareFile;
import dev.buildingmod.macro.queue.QueueInit;
import dev.buildingmod.macro.queue.QueueSchedule;
import dev.buildingmod.macro.queue.ScheduleInit;
import dev.buildingmod.macro.ui.ImportScreen;
import dev.buildingmod.macro.ui.LibraryScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * TEST_GUIDE v4 "Share recordings with friends" (F1-F8) and "Start the queue at a time" (Q1-Q9).
 * Ids are "v4-F1"… so they don't clash with part F (items). Time-based steps set the schedule a few
 * seconds ahead instead of waiting minutes; the decisions are the same code as at a real 21:00.
 */
@SuppressWarnings("UnstableApiUsage")
final class PartV4ShareQueue extends TestWorld {
    private static final String NAME = "fq tower";
    /** The library JSON of the shared recording, to compare with what Import gives back. */
    private static String original;

    @Override
    void run() {
        Kit.closeScreen(c);
        c.runOnClient(mc -> {
            try {
                Services.library.save(ProgramCodec.renamed(recorded, NAME));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        share();
        queue();
        cleanUp();
    }

    // ---- F: share files --------------------------------------------------------------------------

    private static Path sharedFile() {
        return ConfigPaths.shared().resolve(ShareFile.fileName(NAME));
    }

    private void share() {
        Checks.check("v4-F1", "Share makes tower.mcmacro in shared/ with name and author", () -> {
            c.setScreen(() -> new LibraryScreen(null));
            c.waitTicks(3);
            c.runOnClient(mc -> call(mc.gui.screen(), "share", NAME));
            String msg = c.computeOnClient(mc -> (String) get(mc.gui.screen(), "message"));
            Checks.expect(msg.startsWith("Made " + ShareFile.fileName(NAME)), "message: " + msg);
            Checks.expect(Files.exists(sharedFile()), "no file " + sharedFile());
            ShareFile.Info in = FileMacroLibrary.peek(sharedFile());
            String me = c.computeOnClient(mc -> mc.getUser().getName());
            Checks.expect(in.name().equals(NAME) && in.author().equals(me), "header: " + in);
            original = ProgramCodec.encode(c.computeOnClient(mc -> load(NAME)));
            Kit.closeScreen(c);
        });
        Checks.check("v4-F2", "Import lists the file: name, by <player>, blocks, length", () -> {
            deleteFromLibrary(NAME); // like the friend's computer: they don't have it yet
            openImport();
            Object e = entry(sharedFile());
            Checks.expect(e != null, "file not listed");
            String details = c.computeOnClient(mc -> (String) callStatic(ImportScreen.class, "details", e));
            String me = c.computeOnClient(mc -> mc.getUser().getName());
            Checks.expect(details.contains("by " + me) && details.contains(ShareFile.fileName(NAME)), "details: " + details);
            Checks.expect((recorded.raw() != null) == details.contains("long"), "length missing: " + details);
            Checks.expect(entryButton(sharedFile()).startsWith("⇩ Add"), "button: " + entryButton(sharedFile()));
        });
        Checks.check("v4-F3", "⇩ Add: back in My recordings, \"Imported …\", same recording", () -> {
            clickEntry(sharedFile());
            Checks.expect(Kit.screenName(c).equals("LibraryScreen"), "screen: " + Kit.screenName(c));
            String msg = c.computeOnClient(mc -> (String) get(mc.gui.screen(), "message"));
            Checks.expect(msg.startsWith("Imported \"" + NAME + "\""), "message: " + msg);
            MacroProgram back = c.computeOnClient(mc -> load(NAME));
            Checks.expect(back != null && ProgramCodec.encode(back).equals(original),
                    "the imported recording is not the same as the shared one");
            Kit.closeScreen(c);
        });
        Checks.check("v4-F4", "same file again: \"Add again\", copy is \"tower (2)\"", () -> {
            openImport();
            Checks.expect(entryButton(sharedFile()).equals("Add again"), "button: " + entryButton(sharedFile()));
            clickEntry(sharedFile());
            Checks.expect(c.computeOnClient(mc -> load(NAME + " (2)")) != null, "no \"" + NAME + " (2)\"");
            Kit.closeScreen(c);
        });
        Checks.check("v4-F5", "drop a .mcmacro on My recordings and on Import: \"Added: …\" and listed", () -> {
            Path outside = Files.createTempDirectory("fq-drop");
            Path a = outside.resolve("fq dropped a.mcmacro");
            Path b = outside.resolve("fq dropped b.mcmacro");
            Files.write(a, ShareFile.write(new ShareFile.Info("fq dropped a", "friend", 0, 1, 1, 1),
                    ProgramCodec.encode(ProgramCodec.renamed(recorded, "fq dropped a"))));
            Files.write(b, ShareFile.write(new ShareFile.Info("fq dropped b", "friend", 0, 1, 1, 1),
                    ProgramCodec.encode(ProgramCodec.renamed(recorded, "fq dropped b"))));
            c.setScreen(() -> new LibraryScreen(null));
            c.waitTicks(3);
            c.runOnClient(mc -> mc.gui.screen().onFilesDrop(List.of(a)));
            c.waitTicks(2);
            String msg = c.computeOnClient(mc -> (String) get(mc.gui.screen(), "message"));
            Checks.expect(msg.startsWith("Added: fq dropped a"), "My recordings: " + msg);
            Checks.expect(listed("fq dropped a"), "not in My recordings");
            Kit.click(c, "⇩ Import");
            c.runOnClient(mc -> mc.gui.screen().onFilesDrop(List.of(b)));
            c.waitTicks(2);
            msg = c.computeOnClient(mc -> (String) get(mc.gui.screen(), "message"));
            Checks.expect(msg.startsWith("Added: fq dropped b"), "Import: " + msg);
            Kit.click(c, "Back");
            Checks.expect(Kit.screenName(c).equals("LibraryScreen"), "screen: " + Kit.screenName(c));
            Checks.expect(listed("fq dropped b"), "dropped on Import, but missing in My recordings after Back");
            Kit.closeScreen(c);
        });
        Checks.check("v4-F6", "copy a file into shared/, ↻ Refresh lists it", () -> {
            openImport();
            Path f = ConfigPaths.shared().resolve("fq refresh.mcmacro");
            Files.write(f, ShareFile.write(new ShareFile.Info("fq refresh", "friend", 0, 1, 1, 1),
                    ProgramCodec.encode(ProgramCodec.renamed(recorded, "fq refresh"))));
            Checks.expect(entry(f) == null, "listed before Refresh");
            Kit.click(c, "↻ Refresh");
            Checks.expect(entry(f) != null, "not listed after Refresh");
            Kit.closeScreen(c);
        });
        Checks.manual("v4-F6b", "▤ Open folder opens Explorer/Finder", "needs a desktop; CI has no file manager");
        Checks.check("v4-F7", "old .json export in exports/ is listed and imports", () -> {
            Path f = ConfigPaths.exports().resolve("fq old.json");
            Files.createDirectories(f.getParent());
            Files.writeString(f, ProgramCodec.encode(ProgramCodec.renamed(recorded, "fq old")), StandardCharsets.UTF_8);
            openImport();
            Checks.expect(entry(f) != null, "not listed");
            Checks.expect(entryButton(f).startsWith("⇩ Add"), "button: " + entryButton(f));
            clickEntry(f);
            Checks.expect(c.computeOnClient(mc -> load("fq old")) != null, "not imported");
            Kit.closeScreen(c);
        });
        Checks.check("v4-F8", "a .txt renamed to .mcmacro: red \"not a recording file\", button off", () -> {
            Path f = ConfigPaths.shared().resolve("fq bad.mcmacro");
            Files.writeString(f, "hello, this is a text file", StandardCharsets.UTF_8);
            Path empty = ConfigPaths.shared().resolve("fq empty.mcmacro");
            Files.write(empty, new byte[0]);
            openImport();
            for (Path p : List.of(f, empty)) {
                Object e = entry(p);
                Checks.expect(e != null, p.getFileName() + " not listed");
                String details = c.computeOnClient(mc -> (String) callStatic(ImportScreen.class, "details", e));
                Checks.expect(details.contains("Can't read it: this is not a recording file"), "details: " + details);
                Checks.expect(!entryActive(p), p.getFileName() + ": button is not greyed out");
            }
            Kit.closeScreen(c);
        });
    }

    // ---- Q: start the queue at a time ------------------------------------------------------------

    private void queue() {
        c.runOnClient(mc -> QueueInit.queue().clear());
        Checks.check("v4-Q1", "P+Q → ⏰ Later opens the clock screen", () -> {
            Kit.closeScreen(c);
            Kit.combo(c, InputConstants.KEY_Q);
            Checks.expect(Kit.screenName(c).equals("QueueScreen"), "P+Q opened: " + Kit.screenName(c));
            Kit.click(c, "⏰ Later");
            Checks.expect(Kit.screenName(c).equals("ScheduleScreen"), "screen: " + Kit.screenName(c));
            Checks.expect(Kit.hasButton(c, "▲") && Kit.hasButton(c, "▼") && Kit.hasButton(c, "1× Only once"),
                    "buttons: " + Kit.labels(c));
            boolean tool = c.computeOnClient(mc -> dev.buildingmod.macro.api.v4.V4Services.toolButtons.stream()
                    .anyMatch(t -> t.toString().contains("queue-schedule")));
            Checks.expect(tool, "no \"⏰ Start queue later\" on Settings → Tools");
        });
        Checks.check("v4-Q2", "set a time, Turn on: ON and the badge \"Queue at HH:MM (in …)\"", () -> {
            c.runOnClient(mc -> QueueInit.queue().add(ProgramCodec.renamed(recorded, "fq queued")));
            LocalTime at = LocalTime.now().plusMinutes(2).withSecond(0).withNano(0);
            c.runOnClient(mc -> {
                set(mc.gui.screen(), "hour", at.getHour());
                set(mc.gui.screen(), "minute", at.getMinute());
            });
            Kit.click(c, "✔ Turn on");
            QueueSchedule s = ScheduleInit.schedule();
            Checks.expect(s.enabled() && !s.daily() && s.time().equals(at), "schedule: " + s.encode());
            String badge = c.computeOnClient(mc -> ScheduleInit.badgeText());
            String hm = String.format("Queue at %02d:%02d (in ", at.getHour(), at.getMinute());
            Checks.expect(badge != null && badge.startsWith(hm) && !badge.contains("EMPTY"), "badge: " + badge);
            Kit.closeScreen(c);
            Object hud = c.computeOnClient(mc -> callStatic(dev.buildingmod.macro.ui.StatusHud.class, "badge"));
            Checks.expect(hud != null && hud.toString().contains("WAITING"), "status badge: " + hud);
        });
        Checks.check("v4-Q3", "warns 1 minute before, then starts the queue by itself", () -> {
            Kit.clearMessages(c);
            schedule(LocalDateTime.now().plusSeconds(4), false);
            Checks.expect(Kit.waitUntil(c, 100, () -> Kit.told(c, "starts in 1 minute")), "no warning: " + Kit.messages(c));
            Checks.expect(Kit.waitUntil(c, 300, () -> Kit.told(c, "starting the queue with")), "did not start: " + Kit.messages(c));
            Checks.expect(Kit.told(c, "fq queued"), "started the wrong thing: " + Kit.messages(c));
            Checks.expect(c.computeOnClient(mc -> QueueInit.queue().size()) == 0, "still in the queue");
            stopAll();
        });
        Checks.check("v4-Q4", "once: the ⏰ screen says OFF afterwards", () -> {
            Checks.expect(!ScheduleInit.schedule().enabled(), "still on: " + ScheduleInit.schedule().encode());
            Checks.expect(c.computeOnClient(mc -> ScheduleInit.badgeText()) == null, "badge still there");
        });
        Checks.check("v4-Q5", "every day: still ON with the same time after a restart", () -> {
            c.setScreen(() -> new dev.buildingmod.macro.queue.ScheduleScreen(null));
            c.waitTicks(3);
            Kit.click(c, "1× Only once"); // → every day
            Kit.click(c, "✔ Turn on");
            QueueSchedule s = ScheduleInit.schedule();
            Checks.expect(s.enabled() && s.daily(), "schedule: " + s.encode());
            Path file = ConfigPaths.root().resolve("queue_schedule.json");
            QueueSchedule again = QueueSchedule.decode(Files.readString(file, StandardCharsets.UTF_8));
            Checks.expect(again.enabled() && again.daily() && again.time().equals(s.time())
                    && again.next().equals(s.next()), "after restart: " + again.encode() + " vs " + s.encode());
            Kit.closeScreen(c);
        });
        Checks.check("v4-Q6", "something still running at the time: waits, starts right after it", () -> {
            c.runOnClient(mc -> QueueInit.queue().add(ProgramCodec.renamed(recorded, "fq queued")));
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R); // recording = busy
            Checks.expect(c.computeOnClient(mc -> MacroServices.capture.isRecording()), "not recording after P+R");
            schedule(LocalDateTime.now().plusSeconds(2), false);
            c.waitTicks(100); // 5 s: past the time
            Checks.expect(!Kit.told(c, "starting the queue"), "started while recording: " + Kit.messages(c));
            Checks.expect(c.computeOnClient(mc -> QueueInit.queue().size()) == 1, "queue was used while busy");
            Kit.combo(c, InputConstants.KEY_R);
            Checks.expect(Kit.waitUntil(c, 100, () -> Kit.told(c, "starting the queue with")),
                    "did not start after the recording ended: " + Kit.messages(c));
            stopAll();
        });
        Checks.check("v4-Q6b", "busy for more than 30 minutes: says something was still running", () -> {
            c.runOnClient(mc -> QueueInit.queue().add(ProgramCodec.renamed(recorded, "fq queued")));
            Kit.clearMessages(c);
            Kit.combo(c, InputConstants.KEY_R);
            schedule(LocalDateTime.now().plusSeconds(1), false);
            c.waitTicks(50); // WAIT
            // Jump past the 30 minutes: same schedule object, its time moved back.
            schedule(LocalDateTime.now().minusMinutes(31), false);
            Checks.expect(Kit.waitUntil(c, 60, () -> Kit.told(c, "did not start")), "no message: " + Kit.messages(c));
            Kit.combo(c, InputConstants.KEY_R);
            c.waitTicks(10);
            Checks.expect(Kit.told(c, "still running"), "wrong reason: " + Kit.messages(c));
        });
        Checks.check("v4-Q7", "missed by 31+ minutes: chat says it did not start, nothing starts", () -> {
            c.runOnClient(mc -> QueueInit.queue().clear());
            c.runOnClient(mc -> QueueInit.queue().add(ProgramCodec.renamed(recorded, "fq queued")));
            Kit.clearMessages(c);
            schedule(LocalDateTime.now().minusMinutes(31), false);
            Checks.expect(Kit.waitUntil(c, 60, () -> Kit.told(c, "did not start at", "game was closed")),
                    "no message: " + Kit.messages(c));
            c.waitTicks(40);
            Checks.expect(!Kit.running() && c.computeOnClient(mc -> QueueInit.queue().size()) == 1, "something started");
            Checks.expect(!ScheduleInit.schedule().enabled(), "once: should be off now");
        });
        Checks.manual("v4-Q7b", "the real title-screen wait (31 min) and the message on joining",
                "leaving the world ends this test; the same decision is checked in v4-Q7 and QueueScheduleTest");
        Checks.check("v4-Q8", "empty queue: EMPTY! on the badge, at the time nothing starts", () -> {
            c.runOnClient(mc -> QueueInit.queue().clear());
            Kit.clearMessages(c);
            schedule(LocalDateTime.now().plusSeconds(3), false);
            String badge = c.computeOnClient(mc -> ScheduleInit.badgeText());
            Checks.expect(badge != null && badge.endsWith("EMPTY!"), "badge: " + badge);
            Checks.expect(Kit.waitUntil(c, 200, () -> Kit.told(c, "queue is empty, so nothing started")),
                    "no message: " + Kit.messages(c));
            Checks.expect(!Kit.running(), "something started");
        });
        Checks.check("v4-Q9", "✖ Turn off: OFF, the badge disappears", () -> {
            schedule(LocalDateTime.now().plusHours(1), true);
            c.setScreen(() -> new dev.buildingmod.macro.queue.ScheduleScreen(null));
            c.waitTicks(3);
            Kit.click(c, "✖ Turn off");
            Checks.expect(!ScheduleInit.schedule().enabled(), "still on");
            Checks.expect(c.computeOnClient(mc -> ScheduleInit.badgeText()) == null, "badge still there");
            Kit.closeScreen(c);
        });
    }

    private void cleanUp() {
        c.runOnClient(mc -> {
            ScheduleInit.schedule().off();
            QueueInit.queue().clear();
            for (String n : List.of(NAME, NAME + " (2)", "fq dropped a", "fq dropped b", "fq old", "fq refresh")) {
                deleteFromLibrary(n);
            }
        });
        for (String f : List.of(ShareFile.fileName(NAME), "fq dropped a.mcmacro", "fq dropped b.mcmacro",
                "fq refresh.mcmacro", "fq bad.mcmacro", "fq empty.mcmacro")) {
            try {
                Files.deleteIfExists(ConfigPaths.shared().resolve(f));
            } catch (Exception ignored) {
            }
        }
        try {
            Files.deleteIfExists(ConfigPaths.exports().resolve("fq old.json"));
        } catch (Exception ignored) {
        }
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private static void stopAll() {
        c.runOnClient(mc -> {
            if (Services.executor.isRunning()) Services.executor.stop(mc, "test");
        });
        c.waitTicks(5);
    }

    /** Replaces the schedule as if queue_schedule.json said "next = at" (the same as ScheduleInit loads it). */
    private static void schedule(LocalDateTime at, boolean daily) {
        String json = "{\"format\":1,\"enabled\":true,\"daily\":" + daily + ",\"time\":\""
                + at.toLocalTime().withSecond(0).withNano(0) + "\",\"next\":\"" + at.withNano(0) + "\"}";
        c.runOnClient(mc -> {
            try {
                Field f = ScheduleInit.class.getDeclaredField("schedule");
                f.setAccessible(true);
                f.set(null, QueueSchedule.decode(json));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static MacroProgram load(String name) {
        try {
            return Services.library.load(name).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static void deleteFromLibrary(String name) {
        try {
            Services.library.delete(name);
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean listed(String name) {
        return c.computeOnClient(mc -> ((List<String>) get(mc.gui.screen(), "names")).contains(name));
    }

    private void openImport() {
        c.setScreen(() -> new ImportScreen(new LibraryScreen(null)));
        c.waitTicks(3);
    }

    /** The Import screen's row for this file, or null. */
    private static Object entry(Path file) {
        return c.computeOnClient(mc -> {
            for (Object e : (List<?>) get(mc.gui.screen(), "files")) {
                if (((Path) call(e, "path")).getFileName().equals(file.getFileName())) return e;
            }
            return null;
        });
    }

    /** The row's button: rows come first among the screen's widgets, in list order (first page only). */
    private static Button rowButton(Screen s, Path file) {
        List<?> files = (List<?>) get(s, "files");
        int i = 0;
        for (Object e : files) {
            if (((Path) call(e, "path")).getFileName().equals(file.getFileName())) break;
            i++;
        }
        List<AbstractWidget> w = Kit.widgets(s);
        if (i >= files.size() || i >= w.size() || !(w.get(i) instanceof Button b)) {
            throw new AssertionError("no row button for " + file.getFileName() + " (row " + i + ", not on page 1?)");
        }
        return b;
    }

    private static String entryButton(Path file) {
        return c.computeOnClient(mc -> rowButton(mc.gui.screen(), file).getMessage().getString());
    }

    private static boolean entryActive(Path file) {
        return c.computeOnClient(mc -> rowButton(mc.gui.screen(), file).active);
    }

    private static void clickEntry(Path file) {
        c.runOnClient(mc -> rowButton(mc.gui.screen(), file)
                .onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
        c.waitTicks(3);
    }

    static Object get(Object o, String field) {
        try {
            Field f = o.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    static void set(Object o, String field, Object value) {
        try {
            Field f = o.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(o, value);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    static Object call(Object o, String method, Object... args) {
        try {
            for (Method m : o.getClass().getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    return m.invoke(o, args);
                }
            }
            throw new NoSuchMethodException(method);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    static Object callStatic(Class<?> k, String method, Object... args) {
        try {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    return m.invoke(null, args);
                }
            }
            throw new NoSuchMethodException(method);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }
}
