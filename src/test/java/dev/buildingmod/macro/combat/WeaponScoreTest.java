package dev.buildingmod.macro.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WeaponScoreTest {
    // Vanilla main-hand bonuses: sword dmg +(n-1), speed -2.4; axe speed -3.0 .. -3.2
    static double diamondSword(int used) { return WeaponScore.score(6, -2.4, used, 1561, 10); }
    static double diamondAxe() { return WeaponScore.score(8, -3.0, 0, 1561, 10); }
    static double woodenSword() { return WeaponScore.score(3, -2.4, 0, 59, 10); }

    @Test
    void swordBeatsAxeOnDamagePerSecond() {
        assertTrue(diamondSword(0) > diamondAxe());
    }

    @Test
    void anyWeaponBeatsFist() {
        assertTrue(woodenSword() > WeaponScore.fist());
    }

    @Test
    void betterTierWins() {
        assertTrue(diamondSword(0) > woodenSword());
    }

    @Test
    void nearlyBrokenToolIsSkipped() {
        assertEquals(-1, diamondSword(1561 - 100), 0.0); // 100/1561 = 6% < 10%
        assertTrue(diamondSword(1000) > 0);               // 36% left: fine
        assertEquals(-1, WeaponScore.score(6, -2.4, 58, 59, 0), 0.0); // one use left: never
    }

    @Test
    void unbreakableItemsAreFine() {
        assertTrue(WeaponScore.score(5, -2.0, 0, 0, 10) > WeaponScore.fist());
    }
}
