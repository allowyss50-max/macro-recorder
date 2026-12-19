package dev.buildingmod.macro.coop;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ServerKeyTest {
    /** This computer in the test: loopback names and one LAN address. */
    private static final Predicate<String> LOCAL = h -> Set.of("localhost", "127.0.0.1", "::1", "192.168.1.20").contains(h);

    @Test void lanHostAndEveryWayToJoinItGiveTheSameKey() {
        String host = ServerKey.of(51234, null, LOCAL);
        assertEquals("lan:51234", host);
        assertEquals(host, ServerKey.of(-1, "192.168.1.20:51234", LOCAL));   // from the LAN list
        assertEquals(host, ServerKey.of(-1, "localhost:51234", LOCAL));
        assertEquals(host, ServerKey.of(-1, "127.0.0.1:51234", LOCAL));
        assertEquals(host, ServerKey.of(-1, "[::1]:51234", LOCAL));
        assertEquals(host, ServerKey.of(-1, " LocalHost:51234 ", LOCAL));
    }

    @Test void differentLanWorldsStayApart() {
        assertNotEquals(ServerKey.of(51234, null, LOCAL), ServerKey.of(-1, "127.0.0.1:51235", LOCAL));
    }

    @Test void localServerWithoutPortUsesTheDefaultPort() {
        assertEquals("lan:25565", ServerKey.of(-1, "localhost", LOCAL));
        assertEquals("lan:25565", ServerKey.of(-1, "127.0.0.1:25565", LOCAL));
    }

    @Test void remoteServersKeepTheirAddress() {
        assertEquals("play.example.net", ServerKey.of(-1, "Play.Example.net", LOCAL));
        assertEquals("play.example.net:25570", ServerKey.of(-1, "play.example.net:25570", LOCAL));
        assertEquals("10.0.0.5:25565", ServerKey.of(-1, "10.0.0.5:25565", LOCAL));
    }

    @Test void notOnAServer() {
        assertEquals("", ServerKey.of(-1, null, LOCAL));
        assertEquals("", ServerKey.of(-1, "  ", LOCAL));
    }

    @Test void badPortIsNotTreatedAsLan() {
        assertEquals("localhost:abc", ServerKey.of(-1, "localhost:abc", LOCAL));
    }

    @Test void thisComputerNeverLooksUpNames() {
        assertTrue(ServerKey.isThisComputer("localhost"));
        assertTrue(ServerKey.isThisComputer("127.0.0.1"));
        assertTrue(ServerKey.isThisComputer("::1"));
        assertTrue(ServerKey.isThisComputer("0.0.0.0"));
        assertFalse(ServerKey.isThisComputer("8.8.8.8"));
        assertFalse(ServerKey.isThisComputer("play.example.net")); // a name: no DNS on the game thread, not local
        assertFalse(ServerKey.isThisComputer(""));
    }
}
