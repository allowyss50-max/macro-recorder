package dev.buildingmod.macro.sneak;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SneakRulesTest {
    private static Class<?> mc(String name) throws ClassNotFoundException {
        return Class.forName("net.minecraft." + name, false, SneakRulesTest.class.getClassLoader());
    }

    @Test
    void vanillaUseHooksStillHaveTheseNames() throws Exception {
        // reactsToUse() looks for overrides of these; if Mojang renames them every block would look inert.
        Class<?> bb = mc("world.level.block.state.BlockBehaviour");
        for (String use : SneakRules.USE_METHODS) {
            assertTrue(Arrays.stream(bb.getDeclaredMethods()).anyMatch(m -> m.getName().equals(use)),
                    "BlockBehaviour has no " + use + "; methods with 'use': "
                            + Arrays.stream(bb.getDeclaredMethods()).map(m -> m.getName()).filter(n -> n.toLowerCase().contains("use")).distinct().toList());
        }
    }

    @Test
    void interactableBlocksNeedSneakToPlaceAgainst() throws Exception {
        for (String b : List.of("ChestBlock", "CraftingTableBlock", "DoorBlock", "TrapDoorBlock", "FurnaceBlock",
                "LeverBlock", "ButtonBlock", "BedBlock", "AnvilBlock", "BarrelBlock", "FenceGateBlock", "NoteBlock")) {
            assertTrue(SneakRules.reactsToUse(mc("world.level.block." + b)), b + " should need sneak");
        }
    }

    @Test
    void plainBlocksDoNot() throws Exception {
        assertFalse(SneakRules.reactsToUse(mc("world.level.block.Block")));
        assertFalse(SneakRules.reactsToUse(mc("world.level.block.DropExperienceBlock")));
    }

    @Test
    void toggleKeysOverrideSetDown() throws Exception {
        // The reason KeyDriver.hold exists: with "Sneak: Toggle" setDown(true) flips the key.
        Class<?> t = mc("client.ToggleKeyMapping");
        assertTrue(Arrays.stream(t.getDeclaredMethods()).anyMatch(m -> m.getName().equals("setDown")));
    }

    private static Recording rec(boolean... sneak) {
        List<String> ids = List.of("key.forward", SneakRules.SNEAK_KEY);
        Frame[] f = new Frame[sneak.length];
        for (int i = 0; i < sneak.length; i++) f[i] = new Frame(0, 0, 0, new boolean[]{true, sneak[i]}, new int[]{0, 0});
        return new Recording("t", 0, ids, List.of(f), 0, 0, 0);
    }

    @Test
    void sneakingAtReadsTheRecordedShift() {
        Recording r = rec(false, true, true, false);
        assertFalse(SneakRules.sneakingAt(r, 0));
        assertTrue(SneakRules.sneakingAt(r, 1));
        assertTrue(SneakRules.sneakingAt(r, 2));
        assertFalse(SneakRules.sneakingAt(r, 3));
        assertFalse(SneakRules.sneakingAt(r, 4));
        assertFalse(SneakRules.sneakingAt(r, -1));
        assertFalse(SneakRules.sneakingAt(null, 1));
        // Wait frames (no keys) and recordings without the sneak key.
        Recording w = new Recording("w", 0, List.of(SneakRules.SNEAK_KEY), List.of(new Frame(0, 0, 0, new boolean[0], new int[0])), 0, 0, 0);
        assertFalse(SneakRules.sneakingAt(w, 0));
        Recording none = new Recording("n", 0, List.of("key.jump"), List.of(new Frame(0, 0, 0, new boolean[]{true}, new int[]{0})), 0, 0, 0);
        assertFalse(SneakRules.sneakingAt(none, 0));
    }

    @Test
    void standingInTheMiddleOfABlockKeepsTheFeetBlock() {
        Set<BlockPos> solid = Set.of(new BlockPos(0, 63, 0));
        assertEquals(new BlockPos(0, 64, 0), SneakRules.standingFeet(new BlockPos(0, 64, 0), 0.5, 0.5, 0.3, solid::contains));
    }

    @Test
    void hangingOverAnEdgeUsesTheBlockThatHoldsThePlayer() {
        // Block at x=0; the player's centre is at x=1.2 (over air at x=1), box 0.9..1.5 still on block 0.
        Set<BlockPos> solid = Set.of(new BlockPos(0, 63, 0));
        assertEquals(new BlockPos(0, 64, 0), SneakRules.standingFeet(new BlockPos(1, 64, 0), 1.2, 0.5, 0.3, solid::contains));
        // Over a corner: held by the diagonal block.
        Set<BlockPos> corner = Set.of(new BlockPos(0, 63, 0));
        assertEquals(new BlockPos(0, 64, 0), SneakRules.standingFeet(new BlockPos(1, 64, 1), 1.2, 1.2, 0.3, corner::contains));
        // Two candidates: the nearer one wins.
        Set<BlockPos> two = Set.of(new BlockPos(0, 63, 1), new BlockPos(1, 63, 0));
        assertEquals(new BlockPos(0, 64, 1), SneakRules.standingFeet(new BlockPos(1, 64, 1), 1.1, 1.25, 0.3, two::contains));
    }

    @Test
    void slabsAndFloatingCasesKeepTheFeetBlock() {
        // Standing on a bottom slab: the slab is in the feet block itself.
        Set<BlockPos> slab = Set.of(new BlockPos(1, 64, 0), new BlockPos(0, 63, 0));
        assertEquals(new BlockPos(1, 64, 0), SneakRules.standingFeet(new BlockPos(1, 64, 0), 1.2, 0.5, 0.3, slab::contains));
        // Nothing under the box at all (e.g. on an entity): unchanged.
        assertEquals(new BlockPos(5, 64, 5), SneakRules.standingFeet(new BlockPos(5, 64, 5), 5.5, 5.5, 0.3, b -> false));
        // A block next to us that is not under the box does not count.
        Set<BlockPos> far = Set.of(new BlockPos(0, 63, 0));
        assertEquals(new BlockPos(1, 64, 0), SneakRules.standingFeet(new BlockPos(1, 64, 0), 1.5, 0.5, 0.3, far::contains));
    }
}
