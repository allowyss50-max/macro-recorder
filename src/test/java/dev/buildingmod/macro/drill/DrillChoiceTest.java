package dev.buildingmod.macro.drill;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrillChoiceTest {
    static final DrillChoice.Option D3 = new DrillChoice.Option(1, 3, false);
    static final DrillChoice.Option D5 = new DrillChoice.Option(2, 5, false);
    static final DrillChoice.Option INSTA = new DrillChoice.Option(3, 1, true);

    @Test
    void biggestSafeDrillWins() {
        assertEquals(2, DrillChoice.pick(List.of(D3, D5, INSTA), s -> true, s -> s * s * s));
    }

    @Test
    void fallsBackToSmallerDrillWhenTheBigCubeHitsSomething() {
        assertEquals(1, DrillChoice.pick(List.of(D3, D5, INSTA), s -> s <= 3, s -> s * s * s));
    }

    @Test
    void instamineWhenNoDrillIsSafe() {
        assertEquals(3, DrillChoice.pick(List.of(D3, D5, INSTA), s -> false, s -> 27));
    }

    @Test
    void instamineBeatsADrillThatWouldOnlyTakeOneBlock() {
        assertEquals(3, DrillChoice.pick(List.of(D5, INSTA), s -> true, s -> 1));
        assertEquals(2, DrillChoice.pick(List.of(D5), s -> true, s -> 1), "a lone drill is still fine when safe");
    }

    @Test
    void noneWhenNothingIsSafeOrUseful() {
        assertEquals(-1, DrillChoice.pick(List.of(D3, D5), s -> false, s -> 27));
        assertEquals(-1, DrillChoice.pick(List.of(), s -> true, s -> 27));
    }

    @Test
    void instamineDrillPreferredAtTheSameSize() {
        DrillChoice.Option fast3 = new DrillChoice.Option(7, 3, true);
        assertEquals(7, DrillChoice.pick(List.of(D3, fast3), s -> true, s -> 27));
    }
}
