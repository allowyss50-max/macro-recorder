package dev.buildingmod.macro.safety;

import dev.buildingmod.macro.api.modules.SafetyMonitor.ExpectedState;
import dev.buildingmod.macro.safety.SafetyRules.Cell;
import dev.buildingmod.macro.safety.SafetyRules.Fill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * Liquids and missing ground on the way: tops off liquid pouring from above, fills lava or water
 * sources in the next step so the source is gone, and places the top layer / bridges over pools
 * and holes. Uses cheap throwaway blocks only.
 */
final class LiquidGuard {
    static final Set<Item> THROWAWAY = Set.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT,
            Items.NETHERRACK, Items.STONE, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF,
            Items.BLACKSTONE, Items.DEEPSLATE, Items.END_STONE);
    private static final int PLACE_COOLDOWN = 4;
    private static final int MAX_TRIES = 8;

    private static final int SETTLE_TICKS = 40;

    private boolean active;
    private Vec3 lastPos;
    private int settle;
    private int prevSlot;
    private int cooldown;
    private BlockPos lastTarget;
    private int tries;

    boolean isActive() { return active; }

    /** @return null while fine or working, otherwise a stop reason. */
    String tick(Minecraft mc, ExpectedState expected) {
        LocalPlayer p = mc.player;
        // After a teleport (/home, /tp) the new area is still loading and looks like air: wait 2 s.
        Vec3 now = p.position();
        if (lastPos != null && now.distanceToSqr(lastPos) > 64) settle = SETTLE_TICKS;
        lastPos = now;
        if (settle > 0) {
            settle--;
            if (active) finish(mc);
            return null;
        }
        if (cooldown > 0) { cooldown--; return null; }
        BlockPos feet = p.blockPosition();
        Direction ahead = aheadDirection(p, expected);
        boolean goingDown = expected != null && expected.y() < p.getY() - 0.5;
        BlockPos f = ahead == null ? feet : feet.relative(ahead);
        Fill fill = SafetyRules.decideFill(cell(mc, feet.above(2)), cell(mc, f.above()), cell(mc, f),
                cell(mc, f.below()), cell(mc, f.below(2)), ahead != null, goingDown);
        BlockPos target = switch (fill) {
            case NONE -> null;
            case ABOVE_HEAD -> feet.above(2);
            case AHEAD_HEAD -> f.above();
            case AHEAD_FEET -> f;
            case AHEAD_BELOW -> f.below();
        };
        if (target == null || !Hands.inReach(p, target)) { finish(mc); return null; }

        if (target.equals(lastTarget)) {
            if (++tries > MAX_TRIES) {
                finish(mc);
                tries = 0;
                return "Stopped: could not " + describe(fill) + " at " + target.toShortString();
            }
        } else {
            lastTarget = target;
            tries = 1;
        }
        int slot = Hands.ensureInHotbar(mc, LiquidGuard::isThrowaway);
        if (slot < 0) {
            finish(mc);
            boolean dangerous = cell(mc, target).isLava() || fill == Fill.ABOVE_HEAD;
            return dangerous ? "Stopped: need to " + describe(fill) + " but have no throwaway blocks (cobblestone, dirt...)" : null;
        }
        if (!active) {
            active = true;
            prevSlot = p.getInventory().getSelectedSlot();
        }
        Hands.select(p, slot);
        if (!Hands.placeInto(mc, target)) {
            finish(mc);
            return "Stopped: nothing to place against to " + describe(fill) + " at " + target.toShortString();
        }
        cooldown = PLACE_COOLDOWN;
        return null;
    }

    void finish(Minecraft mc) {
        lastTarget = null;
        if (!active) return;
        active = false;
        if (mc.player != null) Hands.select(mc.player, prevSlot);
    }

    static boolean isThrowaway(ItemStack s) {
        return !s.isEmpty() && s.getItem() instanceof BlockItem && THROWAWAY.contains(s.getItem());
    }

    private static String describe(Fill f) {
        return switch (f) {
            case ABOVE_HEAD -> "top off the liquid above";
            case AHEAD_HEAD, AHEAD_FEET -> "seal the liquid ahead";
            case AHEAD_BELOW -> "bridge over the gap";
            case NONE -> "continue";
        };
    }

    /** Horizontal direction the player is heading: towards the expected spot, else along its motion. */
    private static Direction aheadDirection(LocalPlayer p, ExpectedState e) {
        double dx = 0, dz = 0;
        if (e != null) { dx = e.x() - p.getX(); dz = e.z() - p.getZ(); }
        if (dx * dx + dz * dz < 0.3 * 0.3) {
            Vec3 v = p.getDeltaMovement();
            dx = v.x; dz = v.z;
            if (dx * dx + dz * dz < 0.02 * 0.02) return null;
        }
        if (Math.abs(dx) >= Math.abs(dz)) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    static Cell cell(Minecraft mc, BlockPos pos) {
        // Right after a teleport the chunks are not here yet and read as air: that is not a hole to bridge.
        if (!mc.level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return Cell.SOLID;
        BlockState s = mc.level.getBlockState(pos);
        if (!s.getCollisionShape(mc.level, pos).isEmpty()) return Cell.SOLID;
        FluidState fl = s.getFluidState();
        if (!fl.isEmpty()) {
            if (fl.is(FluidTags.LAVA)) return fl.isSource() ? Cell.LAVA_SOURCE : Cell.LAVA_FLOW;
            return fl.isSource() ? Cell.WATER_SOURCE : Cell.WATER_FLOW;
        }
        return s.isAir() ? Cell.AIR : Cell.OTHER;
    }
}
