package dev.buildingmod.macro.inventory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShopBudgetTest {
    @Test
    void limitZeroNeverBuys() {
        assertNotNull(ShopBudget.check(0, 0, 10, 100));
    }

    @Test
    void withinAndOverLimit() {
        assertNull(ShopBudget.check(0, 25, 10, 100));
        assertNull(ShopBudget.check(15, 25, 10, 100));
        assertTrue(ShopBudget.check(20, 25, 10, 100).startsWith("spend limit"));
        assertTrue(ShopBudget.check(25, 25, Double.NaN, 100).startsWith("spend limit"));
    }

    @Test
    void unknownPriceBuysWhileBudgetLeft() {
        assertNull(ShopBudget.check(5, 25, Double.NaN, Double.NaN));
    }

    @Test
    void notEnoughMoney() {
        assertTrue(ShopBudget.check(0, 100, 10, 5).startsWith("not enough money"));
        assertNull(ShopBudget.check(0, 100, 10, Double.NaN), "unknown balance still buys within the limit");
    }
}
