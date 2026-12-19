package dev.buildingmod.macro.schematic;

import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.api.v3.SchematicImporter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * .litematic -> MacroProgram: one segment per region (lowest region first), each a list of PlaceBlock
 * actions in {@link BuildOrder}. Segment origin = targetOrigin + region's lowest corner; action positions
 * are relative to it; blockId carries the orientation properties (see {@link BlockIds}). The raw recording is empty (nothing to replay as input). Action ticks are the step
 * numbers, so progress bars work.
 */
public final class LitematicImporter implements SchematicImporter {
    /** Block-state properties copied into PlaceBlock.blockId (BlockIds convention), in this order. */
    static final List<String> ORIENTATION_PROPS =
            List.of("facing", "axis", "half", "type", "rotation", "hinge", "attachment", "face");

    /** Warnings from the last import (skipped/floating blocks), for the screen. */
    private volatile List<String> lastWarnings = List.of();

    @Override
    public MacroProgram importFile(Path litematic, BlockPos targetOrigin) throws IOException {
        String file = litematic.getFileName().toString();
        String fallback = file.endsWith(".litematic") ? file.substring(0, file.length() - ".litematic".length()) : file;
        Schematic s;
        try (InputStream in = Files.newInputStream(litematic)) {
            s = LitematicReader.read(in, fallback);
        }
        return toProgram(s, targetOrigin);
    }

    public MacroProgram toProgram(Schematic s, BlockPos target) {
        List<Schematic.Region> regions = new ArrayList<>(s.regions());
        regions.sort(Comparator.comparingInt(Schematic.Region::minY)); // stable: file order within a height
        List<Segment> segments = new ArrayList<>();
        List<Placement> placements = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int tick = 0;
        for (Schematic.Region r : regions) {
            BuildOrder.Result plan = BuildOrder.plan(r);
            warnings.addAll(plan.warnings());
            List<MacroAction> actions = new ArrayList<>(plan.steps().size());
            for (BuildOrder.Step st : plan.steps()) {
                actions.add(new MacroAction.PlaceBlock(tick++, new BlockPos(st.x(), st.y(), st.z()), blockId(st),
                        Direction.valueOf(st.face())));
            }
            BlockPos origin = new BlockPos(target.getX() + r.minX(), target.getY() + r.minY(), target.getZ() + r.minZ());
            segments.add(new Segment(segments.size(), origin, "", List.copyOf(actions)));
            placements.add(new Placement(origin, Rotation.NONE));
        }
        lastWarnings = List.copyOf(warnings);
        Recording raw = new Recording(s.name(), System.currentTimeMillis(), List.of(), List.of(),
                target.getX(), target.getY(), target.getZ());
        return new MacroProgram(s.name(), raw, List.copyOf(segments), List.copyOf(placements), 1);
    }

    /** "minecraft:oak_stairs[facing=north,half=bottom]": base id plus the orientation properties it has. */
    static String blockId(BuildOrder.Step st) {
        Map<String, String> keep = new LinkedHashMap<>();
        for (String k : ORIENTATION_PROPS) {
            String v = st.properties().get(k);
            if (v != null && !v.isEmpty()) keep.put(k, v);
        }
        return BlockIds.withProps(st.blockId(), keep);
    }

    public List<String> lastWarnings() {
        return lastWarnings;
    }
}
