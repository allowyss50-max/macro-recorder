package dev.buildingmod.macro.coop;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The "which server am I on" string that co-op windows compare: only windows with the same key form a team.
 *
 * <p>Before, it was the address typed in the server list, so a LAN world did not work: the window hosting the world
 * (Open to LAN) has no server address at all and was never in the team, and two windows that joined the same world
 * as "localhost:51234" and "192.168.1.20:51234" did not see each other. Co-op windows always run on the same
 * computer, so any server on this computer is identified by its port alone: "lan:51234" for the host and for every
 * window that joined it, whatever address it used. Remote servers keep their address as before.
 */
public final class ServerKey {
    private ServerKey() {}

    private static final int DEFAULT_PORT = 25565;
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Map<String, Boolean> LOCAL_CACHE = new ConcurrentHashMap<>();

    /**
     * @param lanHostPort port of the world this window hosts and opened to LAN, or -1
     * @param serverIp    the address this window connected to (server list / direct connect / LAN list), or null
     * @param isLocal     whether a host name or literal address is this computer
     */
    public static String of(int lanHostPort, String serverIp, Predicate<String> isLocal) {
        if (lanHostPort > 0) return "lan:" + lanHostPort;
        if (serverIp == null || serverIp.isBlank()) return "";
        String ip = serverIp.trim().toLowerCase(Locale.ROOT);
        String host = ip;
        int port = DEFAULT_PORT;
        if (ip.startsWith("[")) {                       // [::1]:25565
            int end = ip.indexOf(']');
            if (end > 0) {
                host = ip.substring(1, end);
                port = portAfter(ip, end + 1);
            }
        } else if (ip.indexOf(':') == ip.lastIndexOf(':') && ip.indexOf(':') > 0) { // host:port (one colon)
            int c = ip.indexOf(':');
            host = ip.substring(0, c);
            port = portAfter(ip, c);
        }
        if (port > 0 && isLocal.test(host)) return "lan:" + port;
        return ip;
    }

    private static int portAfter(String s, int colonAt) {
        if (colonAt >= s.length() || s.charAt(colonAt) != ':') return DEFAULT_PORT;
        try {
            int p = Integer.parseInt(s.substring(colonAt + 1).trim());
            return p > 0 && p < 65536 ? p : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * This computer: "localhost", a loopback or wildcard address, or the address of one of its network cards. Only
     * literal addresses are checked (never a DNS lookup on the game thread); results are cached.
     */
    public static boolean isThisComputer(String host) {
        if (host == null || host.isEmpty()) return false;
        if (host.equals("localhost") || host.endsWith(".localhost")) return true;
        boolean literal = IPV4.matcher(host).matches() || host.indexOf(':') >= 0;
        if (!literal) return false;
        return LOCAL_CACHE.computeIfAbsent(host, h -> {
            try {
                InetAddress a = InetAddress.getByName(h);   // literal: parsed, no lookup
                return a.isLoopbackAddress() || a.isAnyLocalAddress() || NetworkInterface.getByInetAddress(a) != null;
            } catch (Exception e) {
                return false;
            }
        });
    }
}
