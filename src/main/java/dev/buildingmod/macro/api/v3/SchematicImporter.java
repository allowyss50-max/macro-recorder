package dev.buildingmod.macro.api.v3;

import dev.buildingmod.macro.api.action.MacroProgram;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.Path;

/** V1. Litematica .litematic (all regions) -> program of PlaceBlock actions in a sensible build order
 *  (bottom-up, supports first, gravity blocks after support). One segment per region; origin = target. */
public interface SchematicImporter {
    MacroProgram importFile(Path litematic, BlockPos targetOrigin) throws IOException;
}
