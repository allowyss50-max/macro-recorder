package dev.buildingmod.macro.homes;

import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.modules.RoutePlanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * W6 route planner. Positions in the returned MoveTo actions are ABSOLUTE world positions (origin 0,0,0),
 * because routes are not part of a recorded segment.
 *
 * plan() = [home teleport actions..., MoveTo(target)] or just [MoveTo(target)]. To come back, call plan()
 * again with the old position (it then uses the home near the target and the home near the start), or
 * use {@link #planRoundTrip} which teleports back with the same home the outbound decision relied on.
 */
public final class HomeRoutePlanner implements RoutePlanner {
    private final HomeStore store;

    public HomeRoutePlanner(HomeStore store) {
        this.store = store;
    }

    public record RoundTrip(List<MacroAction> there, List<MacroAction> back, String explanation) {}

    @Override
    public List<MacroAction> plan(Minecraft mc, BlockPos target) {
        String dim = currentDimension(mc);
        return plan(mc, target, dim);
    }

    /** Same as {@link #plan(Minecraft, BlockPos)} for a target in another dimension. */
    public List<MacroAction> plan(Minecraft mc, BlockPos target, String targetDimension) {
        LocalPlayer p = mc.player;
        if (p == null) return List.of(new MacroAction.MoveTo(0, target));
        RouteMath.Decision d = decide(mc, target, targetDimension);
        List<MacroAction> out = new ArrayList<>();
        if (d.usesTeleport()) {
            out.addAll(HomeActions.teleportTo(d.destination(), p.getYRot(), p.getXRot(),
                    p.getInventory().getSelectedSlot()));
        }
        out.add(new MacroAction.MoveTo(0, target));
        return out;
    }

    /** Way there and way back, decided together: if a home is used, the way back teleports to the anchor home. */
    public RoundTrip planRoundTrip(Minecraft mc, BlockPos target) {
        LocalPlayer p = mc.player;
        if (p == null) return new RoundTrip(List.of(new MacroAction.MoveTo(0, target)), List.of(), "no player");
        BlockPos start = p.blockPosition();
        String dim = currentDimension(mc);
        RouteMath.Decision d = decide(mc, target, dim);
        List<MacroAction> there = plan(mc, target, dim);
        List<MacroAction> back = new ArrayList<>();
        String why;
        if (d.usesTeleport()) {
            back.addAll(HomeActions.teleportTo(d.anchor(), p.getYRot(), p.getXRot(),
                    p.getInventory().getSelectedSlot()));
            why = "teleport to '" + d.destination().name() + "', back via '" + d.anchor().name() + "'";
        } else {
            why = d.anchor() == null ? "walk (no home within " + Settings.homeMaxDistance + " blocks)"
                    : "walk (shorter than teleporting)";
        }
        back.add(new MacroAction.MoveTo(0, start));
        return new RoundTrip(there, back, why);
    }

    public RouteMath.Decision decide(Minecraft mc, BlockPos target, String targetDimension) {
        LocalPlayer p = mc.player;
        BlockPos from = p.blockPosition();
        return RouteMath.decide(
                new RouteMath.Point(currentDimension(mc), from.getX(), from.getY(), from.getZ()),
                new RouteMath.Point(targetDimension, target.getX(), target.getY(), target.getZ()),
                store.all(), Settings.homeMaxDistance);
    }

    static String currentDimension(Minecraft mc) {
        return mc.level == null ? "" : Dimensions.normalize(String.valueOf(mc.level.dimension()));
    }
}
