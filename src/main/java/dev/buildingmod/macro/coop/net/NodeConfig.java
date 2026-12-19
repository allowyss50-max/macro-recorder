package dev.buildingmod.macro.coop.net;

/**
 * Settings of one co-op node. {@link #defaults} gives the production values from the spec; tests
 * shorten the timeouts.
 *
 * @param player        this instance's player name (the account it runs)
 * @param uuid          this instance's account UUID (informational)
 * @param portBase      first localhost port; nodes use portBase..portBase+portCount-1
 * @param portCount     how many instances may run at once (10)
 * @param heartbeatMs   heartbeat period
 * @param memberTimeoutMs a peer silent this long is dropped and its claims released
 * @param claimExpiryMs a claim expires when its holder sent no heartbeat, or its game did not tick, for this long
 * @param scanMs        how often to look for new instances
 * @param claimWaitMs   how long the blocking claim()/tryLock() waits for the leader
 */
public record NodeConfig(String player, String uuid, int portBase, int portCount, long heartbeatMs,
                         long memberTimeoutMs, long claimExpiryMs, long scanMs, long claimWaitMs) {

    public static final int MAX_MEMBERS = 10;

    public NodeConfig {
        if (player == null || player.isBlank()) throw new IllegalArgumentException("player name required");
        if (portBase < 1024 || portBase + portCount > 65536) throw new IllegalArgumentException("bad port range");
        if (portCount < 1 || portCount > MAX_MEMBERS) throw new IllegalArgumentException("1..10 ports");
        if (uuid == null) uuid = "";
    }

    public static NodeConfig defaults(String player, String uuid, int portBase) {
        return new NodeConfig(player, uuid, portBase, MAX_MEMBERS, 1000, 10_000, 30_000, 1000, 250);
    }
}
