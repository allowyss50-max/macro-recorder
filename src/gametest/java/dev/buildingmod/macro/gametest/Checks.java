package dev.buildingmod.macro.gametest;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Soft checks: every TEST_GUIDE number runs on its own, a failure is written down and the next one
 * still runs. At the end the report (test-report.md in the run folder) lists PASS / FAIL / MANUAL.
 */
final class Checks {
    static final Logger LOG = LoggerFactory.getLogger("macrorecorder-test");

    enum Status { PASS, FAIL, MANUAL, PENDING }

    record Result(String id, String what, Status status, String detail) {}

    private static final List<Result> RESULTS = new ArrayList<>();

    private Checks() {}

    interface Body {
        void run() throws Exception;
    }

    static void check(String id, String what, Body body) {
        try {
            body.run();
            add(new Result(id, what, Status.PASS, ""));
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            if (!(t instanceof AssertionError)) msg = t.getClass().getSimpleName() + ": " + msg;
            LOG.error("[CHECK] {} FAILED: {}", id, msg, t);
            add(new Result(id, what, Status.FAIL, msg));
        }
    }

    static void manual(String id, String what, String why) {
        add(new Result(id, what, Status.MANUAL, why));
    }

    /**
     * Like {@link #check}, for a check whose fix is not merged yet: a failure is listed as PENDING
     * (waiting for {@code waitingFor}) instead of FAIL. Returns true when it passed.
     */
    static boolean checkPending(String id, String what, String waitingFor, Body body) {
        try {
            body.run();
            add(new Result(id, what, Status.PASS, ""));
            return true;
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            if (!(t instanceof AssertionError)) msg = t.getClass().getSimpleName() + ": " + msg;
            LOG.warn("[CHECK] {} PENDING ({}): {}", id, waitingFor, msg);
            add(new Result(id, what, Status.PENDING, "waiting for " + waitingFor + ": " + msg));
            return false;
        }
    }

    /** True if the check with this id was recorded as FAIL. */
    static synchronized boolean failed(String id) {
        return RESULTS.stream().anyMatch(r -> r.id().equals(id) && r.status() == Status.FAIL);
    }

    static void expect(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static synchronized void add(Result r) {
        RESULTS.add(r);
        LOG.info("[CHECK] {} {} {}{}", r.status(), r.id(), r.what(), r.detail().isEmpty() ? "" : " :: " + r.detail());
        if (r.status() == Status.FAIL) annotate("warning", "Game test " + r.id() + " failed", r.what() + ": " + r.detail());
        write();
    }

    /**
     * On GitHub Actions: a FAIL also becomes a warning annotation on the run, so a branch's failures
     * (with their detail) can be read from the run page or the API without downloading the report.
     * Written to the real stdout: Minecraft's System.out adds a log prefix, and the command must start the line.
     */
    static void annotate(String level, String title, String text) {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))) return;
        String msg = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A");
        title = title.replace("%", "%25").replace(",", "%2C").replace("::", ": ");
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(java.io.FileDescriptor.out);
            out.write(("\n::" + level + " title=" + title + "::" + msg + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ignored) {
        }
    }

    /** One notice with the totals and the failed ids (end of a test class). */
    static synchronized void annotateSummary(String suite) {
        long pass = RESULTS.stream().filter(r -> r.status() == Status.PASS).count();
        annotate("notice", suite + ": PASS " + pass + " FAIL " + failures(), "failed: " + (failures() == 0 ? "none" : failedIds()));
    }

    static synchronized long failures() {
        return RESULTS.stream().filter(r -> r.status() == Status.FAIL).count();
    }

    static synchronized String failedIds() {
        StringBuilder sb = new StringBuilder();
        for (Result r : RESULTS) if (r.status() == Status.FAIL) sb.append(sb.isEmpty() ? "" : ", ").append(r.id());
        return sb.toString();
    }

    static synchronized void write() {
        StringBuilder sb = new StringBuilder("# In-game test report\n\n");
        long pass = RESULTS.stream().filter(r -> r.status() == Status.PASS).count();
        sb.append("PASS ").append(pass).append(" · FAIL ").append(failures()).append(" · MANUAL ")
                .append(RESULTS.stream().filter(r -> r.status() == Status.MANUAL).count());
        long pending = RESULTS.stream().filter(r -> r.status() == Status.PENDING).count();
        if (pending > 0) sb.append(" · PENDING ").append(pending);
        sb.append("\n\n");
        sb.append("| # | Check | Result | Detail |\n|---|---|---|---|\n");
        for (Result r : RESULTS) {
            String icon = switch (r.status()) {
                case PASS -> "✅";
                case FAIL -> "❌";
                case MANUAL -> "👤";
                case PENDING -> "⏳";
            };
            sb.append("| ").append(r.id()).append(" | ").append(r.what().replace("|", "/")).append(" | ").append(icon)
                    .append(" | ").append(r.detail().replace("|", "/").replace("\n", " ")).append(" |\n");
        }
        try {
            Path p = FabricLoader.getInstance().getGameDir().resolve("test-report.md");
            Files.writeString(p, sb.toString());
        } catch (IOException e) {
            LOG.warn("Could not write the report", e);
        }
    }
}
