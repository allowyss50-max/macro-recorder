package dev.buildingmod.macro.api.modules;

/** Result of a per-tick step of any module. FAILED carries a human-readable reason for the HUD. */
public record TaskStatus(State state, String reason) {
    public enum State { RUNNING, DONE, FAILED }
    public static final TaskStatus RUNNING = new TaskStatus(State.RUNNING, "");
    public static final TaskStatus DONE = new TaskStatus(State.DONE, "");
    public static TaskStatus failed(String reason) { return new TaskStatus(State.FAILED, reason); }
}
