package dev.buildingmod.macro.drill;

import dev.buildingmod.macro.api.v4.AreaMath;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/** {@link BreakRules.Cells} backed by the client world. Caches block states, so make a new one per question. */
public final class McCells implements BreakRules.Cells {
    private final ClientLevel level;
    private final Map<Long, BlockState> cache = new HashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private final boolean caching;

    public McCells(ClientLevel level) {
        this(level, true);
    }

    /** caching = false for one pass over a big area (each cell read once). */
    public McCells(ClientLevel level, boolean caching) {
        this.level = level;
        this.caching = caching;
    }

    private BlockPos at(long c) {
        return pos.set(AreaMath.x(c), AreaMath.y(c), AreaMath.z(c));
    }

    /** null = not loaded or outside the world's height. */
    public BlockState state(long c) {
        if (caching) {
            BlockState s = cache.get(c);
            if (s != null || cache.containsKey(c)) return s;
        }
        BlockPos p = at(c);
        BlockState s = level.isOutsideBuildHeight(p) || !level.isLoaded(p) ? null : level.getBlockState(p);
        if (caching) cache.put(c, s);
        return s;
    }

    @Override public boolean loaded(long c) { return state(c) != null; }
    @Override public boolean air(long c) { BlockState s = state(c); return s != null && s.isAir(); }
    @Override public boolean liquid(long c) { BlockState s = state(c); return s != null && !s.getFluidState().isEmpty(); }
    @Override public boolean blockEntity(long c) { BlockState s = state(c); return s != null && s.hasBlockEntity(); }

    @Override
    public String baseId(long c) {
        BlockState s = state(c);
        return s == null ? "" : BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
    }

    @Override
    public boolean unbreakable(long c) {
        BlockState s = state(c);
        return s != null && s.getDestroySpeed(level, at(c)) < 0;
    }
}
