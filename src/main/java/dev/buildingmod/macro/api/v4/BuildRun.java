package dev.buildingmod.macro.api.v4;

import dev.buildingmod.macro.api.action.BlockIds;
import dev.buildingmod.macro.api.action.MacroAction;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import dev.buildingmod.macro.api.action.Segment;
import dev.buildingmod.macro.exec.PlaceAim;
import dev.buildingmod.macro.exec.Plan;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the running program wants where: world position -> block id with its (rotated) orientation,
 * "minecraft:oak_stairs[facing=east,half=bottom]". Built once per run from the first repetition's
 * placements. Also the box around all of it (the area that "clear the area first" empties).
 */
public final class BuildRun {
    public final MacroProgram program;
    /** AreaMath.key -> wanted block (with rotated orientation props). Empty for recordings without blocks. */
    public final Map<Long, String> wanted;
    public final int minX, minY, minZ, maxX, maxY, maxZ;

    private BuildRun(MacroProgram program, Map<Long, String> wanted, int[] box) {
        this.program = program;
        this.wanted = wanted;
        this.minX = box[0];
        this.minY = box[1];
        this.minZ = box[2];
        this.maxX = box[3];
        this.maxY = box[4];
        this.maxZ = box[5];
    }

    public static BuildRun of(MacroProgram program) {
        Map<Long, String> wanted = new HashMap<>();
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        List<Segment> segs = program == null || program.segments() == null ? List.of() : program.segments();
        for (int s = 0; s < segs.size(); s++) {
            Placement pl = Plan.placementFor(program, s);
            List<MacroAction> actions = segs.get(s).actions() == null ? List.of() : segs.get(s).actions();
            for (MacroAction a : actions) {
                if (a instanceof MacroAction.BreakBlock b) {
                    // Placed and then broken again in the recording: the build does not want it there.
                    BlockPos w = pl.toWorld(b.rel());
                    wanted.remove(AreaMath.key(w.getX(), w.getY(), w.getZ()));
                    continue;
                }
                if (!(a instanceof MacroAction.PlaceBlock p)) continue;
                BlockPos w = pl.toWorld(p.rel());
                String id = BlockIds.withProps(BlockIds.baseId(p.blockId()),
                        PlaceAim.rotate(BlockIds.props(p.blockId()), pl.rotation()));
                wanted.put(AreaMath.key(w.getX(), w.getY(), w.getZ()), id);
                box[0] = Math.min(box[0], w.getX());
                box[1] = Math.min(box[1], w.getY());
                box[2] = Math.min(box[2], w.getZ());
                box[3] = Math.max(box[3], w.getX());
                box[4] = Math.max(box[4], w.getY());
                box[5] = Math.max(box[5], w.getZ());
            }
        }
        if (wanted.isEmpty()) box = new int[]{0, 0, 0, -1, -1, -1};
        return new BuildRun(program, wanted, box);
    }

    /** The program places blocks (a build), not only a movement/mining recording. */
    public boolean isBuild() {
        return !wanted.isEmpty();
    }

    public boolean inBox(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public long boxVolume() {
        if (!isBuild()) return 0;
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }

    public String wantedAt(int x, int y, int z) {
        return wanted.get(AreaMath.key(x, y, z));
    }
}
