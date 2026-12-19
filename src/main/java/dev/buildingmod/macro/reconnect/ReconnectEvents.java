package dev.buildingmod.macro.reconnect;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Public signals for the executor (V10). Two ways to read them, use either:
 * <ul>
 *   <li>poll {@link #consumeResume()} once per tick: true exactly once after a rejoin that interrupted a task;</li>
 *   <li>or register {@link #onResume(Runnable)}: called on the client thread at the same moment.</li>
 * </ul>
 * {@link #isRecovering()} is true from the kick / lobby detection until resume (or giving up): keep the
 * task paused, don't stop it. A task "was interrupted" when {@code Services.executor.isRunning()} was true
 * in the last tick before the disconnect or lobby.
 */
public final class ReconnectEvents {
    private ReconnectEvents() {}

    private static volatile boolean recovering;
    private static volatile boolean inLobby;
    private static volatile boolean resumePending;
    private static volatile String status = "";
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public static boolean isRecovering() { return recovering; }
    public static boolean inLobby() { return inLobby; }
    /** Short text for a HUD, e.g. "Reconnecting in 8 s (attempt 2)". "" when idle. */
    public static String status() { return status; }

    /** True once after a successful rejoin when a task had been interrupted. */
    public static boolean consumeResume() {
        if (!resumePending) return false;
        resumePending = false;
        return true;
    }

    public static void onResume(Runnable listener) { listeners.add(listener); }

    // ---- package-private setters used by the reconnect module ----

    static void setRecovering(boolean v) { recovering = v; if (!v) status = ""; }
    static void setInLobby(boolean v) { inLobby = v; }
    static void setStatus(String s) { status = s == null ? "" : s; }

    static void signalResume() {
        recovering = false;
        status = "";
        resumePending = true;
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger("macrorecorder/reconnect").warn("Resume listener failed", e);
            }
        }
    }

    static void clearResume() { resumePending = false; }
}
