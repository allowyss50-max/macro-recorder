package dev.buildingmod.macro.homes;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.action.MacroAction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Turns a recorded {@link Home} into contract actions the executor already knows:
 * Command (with teleports=true when it is the step that teleports), GuiClick (slot based, so it works
 * at any GUI scale), and a wait after the teleporting step.
 *
 * A wait is a RawInput whose frames have EMPTY key arrays: "hold nothing for one tick". The frames keep
 * the camera where it is (yaw/pitch passed in) and the current hotbar slot.
 */
public final class HomeActions {
    private HomeActions() {}

    public static List<MacroAction> teleportTo(Home home, float yaw, float pitch, int hotbarSlot) {
        List<MacroAction> out = new ArrayList<>();
        List<TeleportStep> steps = home.steps();
        for (int i = 0; i < steps.size(); i++) {
            TeleportStep s = steps.get(i);
            boolean last = i == steps.size() - 1;
            if (i > 0 && s.delayTicks() > 0) {
                // Gives the server time to open the menu; capped so a slow recording doesn't stall playback.
                out.add(idle(Math.min(s.delayTicks(), 40), yaw, pitch, hotbarSlot));
            }
            if (s.isCommand()) {
                out.add(new MacroAction.Command(0, s.command(), last));
            } else {
                out.add(new MacroAction.GuiClick(0, s.title(), s.slot(), s.button(),
                        s.clickType().isEmpty() ? "PICKUP" : s.clickType(), s.expectedItemId()));
            }
        }
        out.add(idle(Math.max(home.settleTicks(), 20), yaw, pitch, hotbarSlot));
        return out;
    }

    static MacroAction.RawInput idle(int ticks, float yaw, float pitch, int hotbarSlot) {
        Frame f = new Frame(yaw, pitch, hotbarSlot, new boolean[0], new int[0]);
        return new MacroAction.RawInput(0, List.copyOf(Collections.nCopies(ticks, f)));
    }
}
