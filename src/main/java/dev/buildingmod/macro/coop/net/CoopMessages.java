package dev.buildingmod.macro.coop.net;

/**
 * Message type names on the co-op wire. Types starting with {@code net.} belong to the transport
 * (V8, this package) and cannot be sent through {@link CoopNode#broadcast}/{@link CoopNode#send}.
 * Every other type is application traffic (V9 work split); its body is shaped by the sender.
 */
public final class CoopMessages {
    private CoopMessages() {}

    /** Wire protocol version; peers with another version are refused. */
    public static final int PROTOCOL = 1;
    /** First field every peer must send, so a foreign program on a co-op port is ignored. */
    public static final String MAGIC = "macrorecorder-coop";

    // ---- application (V9) ----
    /** Leader -> all: {runId, program: ProgramCodec.encode(...)} */
    public static final String PROGRAM = "program";
    /** Leader -> all: start the shared run. */
    public static final String START = "start";
    /** Leader -> all: stop the shared run. */
    public static final String STOP = "stop";
    /** Leader -> all: {runId, version, queues:{player:[[seg,idx],...]}} */
    public static final String PLAN = "plan";
    /** Member -> all: {items:{itemId:count}} what this member carries / has collected. */
    public static final String MATERIAL_STATUS = "material_status";
    /** Leader -> all: {player:{itemId:count}} what each member still needs. */
    public static final String NEEDS = "needs";

    // ---- transport (V8 only) ----
    public static final String NET_PREFIX = "net.";
    static final String HELLO = "net.hello";
    static final String HEARTBEAT = "net.heartbeat";
    static final String BYE = "net.bye";
    static final String CLAIM = "net.claim";
    static final String CLAIM_RES = "net.claim_res";
    static final String CLAIM_EVENT = "net.claim_event";
    static final String RUN = "net.run";
    static final String SYNC = "net.sync";

    public static boolean isTransport(String type) {
        return type != null && type.startsWith(NET_PREFIX);
    }
}
