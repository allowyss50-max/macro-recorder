package dev.buildingmod.macro.homes;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RouteMathTest {
    private static final String OW = "minecraft:overworld";

    private static Home home(String name, int x, int z) {
        return new Home(name, OW, x, 64, z, List.of(TeleportStep.command("home " + name, 0)), 40, 0);
    }

    private static RouteMath.Point at(int x, int z) {
        return new RouteMath.Point(OW, x, 64, z);
    }

    @Test
    void walksWhenNoHomeNearby() {
        List<Home> homes = List.of(home("far", 500, 0), home("chest", 2000, 0));
        RouteMath.Decision d = RouteMath.decide(at(0, 0), at(2010, 0), homes, 100);
        assertFalse(d.usesTeleport());
        assertNull(d.anchor());
    }

    @Test
    void teleportsWhenHomeNearbyAndShorter() {
        List<Home> homes = List.of(home("base", 50, 0), home("storage", 2000, 0));
        RouteMath.Decision d = RouteMath.decide(at(0, 0), at(2010, 0), homes, 100);
        assertTrue(d.usesTeleport());
        assertEquals("storage", d.destination().name());
        assertEquals("base", d.anchor().name());
    }

    @Test
    void walksWhenTargetIsCloseAnyway() {
        List<Home> homes = List.of(home("base", 10, 0), home("storage", 40, 0));
        RouteMath.Decision d = RouteMath.decide(at(0, 0), at(30, 0), homes, 100);
        assertFalse(d.usesTeleport());
    }

    @Test
    void hundredBlockRuleIsHorizontalAndInclusive() {
        List<Home> homes = List.of(home("edge", 100, 0), home("storage", 3000, 0));
        assertTrue(RouteMath.decide(at(0, 0), at(3000, 5), homes, 100).usesTeleport());
        List<Home> tooFar = List.of(home("edge", 101, 0), home("storage", 3000, 0));
        assertFalse(RouteMath.decide(at(0, 0), at(3000, 5), tooFar, 100).usesTeleport());
    }

    @Test
    void anchorMustBeInSameDimension() {
        Home nether = new Home("n", "minecraft:the_nether", 0, 64, 0, List.of(TeleportStep.command("home n", 0)), 40, 0);
        List<Home> homes = List.of(nether, home("storage", 3000, 0));
        assertFalse(RouteMath.decide(at(0, 0), at(3000, 0), homes, 100).usesTeleport());
    }

    @Test
    void otherDimensionTargetNeedsHomeThere() {
        Home nether = new Home("n", "minecraft:the_nether", 10, 64, 10, List.of(TeleportStep.command("home n", 0)), 40, 0);
        List<Home> homes = List.of(home("base", 5, 5), nether);
        RouteMath.Decision d = RouteMath.decide(at(0, 0), new RouteMath.Point("minecraft:the_nether", 20, 64, 20), homes, 100);
        assertTrue(d.usesTeleport());
        assertEquals("n", d.destination().name());
    }

    @Test
    void roundTripIsSymmetric() {
        List<Home> homes = List.of(home("base", 50, 0), home("storage", 2000, 0));
        RouteMath.Decision back = RouteMath.decide(at(2010, 0), at(0, 0), homes, 100);
        assertTrue(back.usesTeleport());
        assertEquals("base", back.destination().name());
    }

    @Test
    void dimensionNamesAreNormalised() {
        assertEquals(OW, Dimensions.normalize("ResourceKey[minecraft:dimension / minecraft:overworld]"));
        assertEquals(OW, Dimensions.normalize("overworld"));
        assertTrue(Dimensions.same(OW, "ResourceKey[minecraft:dimension / minecraft:overworld]"));
    }
}
