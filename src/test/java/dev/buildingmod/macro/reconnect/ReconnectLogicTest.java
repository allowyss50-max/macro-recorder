package dev.buildingmod.macro.reconnect;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReconnectLogicTest {
    @Test
    void addressesCompareLoosely() {
        assertEquals("play.example.net", ReconnectLogic.normalizeAddress(" Play.Example.net:25565 "));
        assertTrue(ReconnectLogic.sameServer("play.example.net", "PLAY.example.net:25565"));
        assertFalse(ReconnectLogic.sameServer("play.example.net", "play.example.net:25566"));
        assertFalse(ReconnectLogic.sameServer("", ""));
    }

    @Test
    void backoffDoublesAndCaps() {
        assertEquals(10, ReconnectLogic.backoffSeconds(10, 1));
        assertEquals(20, ReconnectLogic.backoffSeconds(10, 2));
        assertEquals(80, ReconnectLogic.backoffSeconds(10, 4));
        assertEquals(300, ReconnectLogic.backoffSeconds(10, 10));
        assertEquals(300, ReconnectLogic.backoffSeconds(10, 1000));
        assertEquals(1, ReconnectLogic.backoffSeconds(0, 1));
    }

    @Test
    void ownLowHealthExitAndBansAreNotRetried() {
        assertFalse(ReconnectLogic.shouldReconnect("[Macro Recorder] Left the world: health dropped", 20f));
        assertFalse(ReconnectLogic.shouldReconnect("Connection lost", 1.5f));
        assertFalse(ReconnectLogic.shouldReconnect("You are banned from this server", 20f));
        assertFalse(ReconnectLogic.shouldReconnect("You are not whitelisted on this server!", 20f));
        assertTrue(ReconnectLogic.shouldReconnect("Kicked for spamming", 20f));
        assertTrue(ReconnectLogic.shouldReconnect("Timed out", 0f), "dead players still reconnect");
        assertTrue(ReconnectLogic.shouldReconnect(null, 20f));
    }

    @Test
    void patternsAreCaseInsensitiveRegexWithPlainFallback() {
        assertTrue(ReconnectLogic.matches("lobby|hub", "Welcome to the HUB"));
        assertTrue(ReconnectLogic.matches("^lobby-\\d+$", "Lobby-3"));
        assertTrue(ReconnectLogic.matches("[lobby", "the [Lobby server"), "invalid regex -> contains");
        assertFalse(ReconnectLogic.matches("", "anything"));
        assertFalse(ReconnectLogic.matches("lobby", null));
        assertFalse(ReconnectLogic.matches("lobby", "Survival"));
    }

    @Test
    void formattingAndSlashesAreStripped() {
        assertEquals("LOBBY 1", ReconnectLogic.stripFormatting("§6§lLOBBY §r1"));
        assertEquals("server survival", ReconnectLogic.commandWithoutSlash(" /server survival "));
        assertEquals("", ReconnectLogic.commandWithoutSlash(null));
    }

    @Test
    void configRoundTripsAndSanitizes() {
        ServerRule r = new ServerRule("play.example.net");
        r.detect = ServerRule.Detect.TAB_HEADER;
        r.pattern = "hub";
        r.rejoinCommand = "/server survival";
        List<ServerRule> back = ReconnectConfig.parse(ReconnectConfig.toJson(List.of(r)));
        assertEquals(1, back.size());
        assertEquals("play.example.net", back.get(0).address);
        assertEquals(ServerRule.Detect.TAB_HEADER, back.get(0).detect);
        assertEquals("hub", back.get(0).pattern);

        List<ServerRule> odd = ReconnectConfig.parse("{\"servers\":[{\"address\":\"a\",\"delaySeconds\":999},null]}");
        assertEquals(1, odd.size());
        assertEquals(60, odd.get(0).delaySeconds);
        assertEquals("server survival", odd.get(0).rejoinCommand, "missing fields keep their defaults");
        assertTrue(ReconnectConfig.parse("").isEmpty());
    }

    @Test
    void detectCycles() {
        assertEquals(ServerRule.Detect.SCOREBOARD_TITLE, ServerRule.Detect.OFF.next());
        assertEquals(ServerRule.Detect.OFF, ServerRule.Detect.DIMENSION.next());
    }
}
