package dev.buildingmod.macro.inventory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BalanceParserTest {
    @Test
    void keywordLines() {
        assertEquals(1234.5, BalanceParser.parse(List.of("§eOnline: 4", "§6Balance: §f$1,234.50"), ""), 1e-9);
        assertEquals(12500, BalanceParser.parse(List.of("Money 12.5k"), ""), 1e-9);
        assertEquals(3400, BalanceParser.parse(List.of("Coins: 3 400"), ""), 1e-9);
        assertEquals(12.5, BalanceParser.parse(List.of("Money: 12,5"), ""), 1e-9);
    }

    @Test
    void hintWins() {
        List<String> lines = List.of("Kills: 30", "Gems: 7", "Balance: 99");
        assertEquals(7, BalanceParser.parse(lines, "gems"), 1e-9);
        assertEquals(99, BalanceParser.parse(lines, ""), 1e-9);
    }

    @Test
    void nothing() {
        assertTrue(Double.isNaN(BalanceParser.parse(List.of("Kills: 3", "www.server.net"), "")));
        assertTrue(Double.isNaN(BalanceParser.parse(List.of("Balance: none"), "")));
    }
}
