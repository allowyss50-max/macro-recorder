package dev.buildingmod.macro.part;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.v4.ToolButton;
import dev.buildingmod.macro.api.v4.V4Services;

/**
 * X4 entry: "✂ Build a part" on the Tools tab (also on the schematic screen). Remembers the whole build
 * while a part of it is selected, so the screen can always go back to the whole thing.
 */
public final class PartInit {
    private PartInit() {}

    /** The whole program the current part was cut from, and the part we handed to Services.selected. */
    static MacroProgram whole;
    static MacroProgram part;
    /** Last part box the player chose for {@link #whole}, null = whole build. */
    static PartFilter.Box lastBox;

    public static void init() {
        V4Services.toolButtons.add(new ToolButton("build-part", "✂ Build a part",
                "Build only some layers or one piece of the selected build.", PartScreen::new));
    }

    /** The whole build behind the current selection: the original if a part of it is selected. */
    static MacroProgram wholeOfSelected() {
        MacroProgram sel = Services.selected;
        if (sel != null && sel == part && whole != null) return whole;
        return sel;
    }

    static void select(MacroProgram wholeProgram, MacroProgram partProgram, PartFilter.Box box) {
        whole = wholeProgram;
        part = partProgram;
        lastBox = box;
        Services.selected = partProgram;
    }

    static void selectWhole(MacroProgram wholeProgram) {
        whole = null;
        part = null;
        lastBox = null;
        Services.selected = wholeProgram;
    }
}
