package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.client.Minecraft;

import java.util.Map;

/** V2. Dry run + material list. Item ids -> counts. */
public interface MaterialPlanner {
    /** Everything the program will consume (placed blocks, used items), already-placed blocks excluded. */
    Map<String, Integer> required(Minecraft mc, MacroProgram program);
    /** What is available now: inventory + all configured source chests (last seen contents). */
    Map<String, Integer> available(Minecraft mc);
}
