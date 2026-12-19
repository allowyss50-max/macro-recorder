package dev.buildingmod.macro.inventory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Finding, opening, reading and emptying containers (chests, trapped chests, barrels, shulker boxes). */
final class Containers {
    private Containers() {}

    static String dimension(Minecraft mc) {
        return mc.level == null ? "" : mc.level.dimension().identifier().toString();
    }

    /** Memory key of a container; both halves of a double chest share the key of the non-LEFT half. */
    static String key(Minecraft mc, BlockPos p) {
        if (mc.level != null) {
            BlockState st = mc.level.getBlockState(p);
            if (st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) == ChestType.LEFT) {
                p = ChestBlock.getConnectedBlockPos(p, st);
            }
        }
        return ChestMemory.key(dimension(mc), p.getX(), p.getY(), p.getZ());
    }

    static BlockPos posOf(String key) {
        String[] parts = key.split("\\|");
        return new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
    }

    static String dimensionOf(String key) {
        return key.substring(0, key.indexOf('|'));
    }

    static boolean isContainer(BlockEntity be) {
        return be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity;
    }

    /** Containers in loaded chunks within render distance, nearest first. One entry per double chest. */
    static List<BlockPos> scan(Minecraft mc) {
        List<BlockPos> out = new ArrayList<>();
        if (mc.level == null || mc.player == null) return out;
        int r = mc.options.getEffectiveRenderDistance();
        BlockPos me = mc.player.blockPosition();
        int pcx = me.getX() >> 4, pcz = me.getZ() >> 4;
        for (int cx = pcx - r; cx <= pcx + r; cx++) {
            for (int cz = pcz - r; cz <= pcz + r; cz++) {
                if (!mc.level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = mc.level.getChunk(cx, cz);
                for (Map.Entry<BlockPos, BlockEntity> e : chunk.getBlockEntities().entrySet()) {
                    if (!isContainer(e.getValue())) continue;
                    BlockState st = e.getValue().getBlockState();
                    // a double chest is two block entities that open the same inventory: keep one half
                    if (st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) == ChestType.LEFT) continue;
                    out.add(e.getKey().immutable());
                }
            }
        }
        out.sort(Comparator.comparingDouble(p -> p.distSqr(me)));
        return out;
    }

    /** The face of `pos` that points at the player. */
    static Direction faceTowards(BlockPos pos, Vec3 eye) {
        double dx = eye.x - (pos.getX() + 0.5), dy = eye.y - (pos.getY() + 0.5), dz = eye.z - (pos.getZ() + 0.5);
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ay >= ax && ay >= az) return dy > 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    static void lookAt(LocalPlayer p, Vec3 target) {
        Vec3 eye = p.getEyePosition();
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        p.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, h)));
    }

    /** Right-click the container at pos. */
    static void open(Minecraft mc, BlockPos pos) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) return;
        Vec3 center = Vec3.atCenterOf(pos);
        lookAt(p, center);
        Direction face = faceTowards(pos, p.getEyePosition());
        Vec3 hit = center.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
    }

    /** The open container menu (not the player's own inventory), or null. */
    static AbstractContainerMenu openMenu(Minecraft mc) {
        Screen s = mc.gui.screen();
        if (!(s instanceof AbstractContainerScreen<?> cs) || mc.player == null) return null;
        AbstractContainerMenu m = cs.getMenu();
        return m == mc.player.inventoryMenu ? null : m;
    }

    static String openTitle(Minecraft mc) {
        Screen s = mc.gui.screen();
        return s == null ? "" : BalanceParser.strip(s.getTitle().getString());
    }

    /** Slots of the menu that belong to the container, not to the player. */
    static List<Slot> containerSlots(Minecraft mc, AbstractContainerMenu menu) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : menu.slots) if (s.container != mc.player.getInventory()) out.add(s);
        return out;
    }

    static Map<String, Integer> contents(Minecraft mc, AbstractContainerMenu menu) {
        Map<String, Integer> m = new HashMap<>();
        for (Slot s : containerSlots(mc, menu)) {
            ItemStack st = s.getItem();
            if (!st.isEmpty()) m.merge(InvUtil.id(st), st.getCount(), Integer::sum);
        }
        return m;
    }

    /** First container slot holding itemId, or null. */
    static Slot firstWith(Minecraft mc, AbstractContainerMenu menu, String itemId) {
        for (Slot s : containerSlots(mc, menu)) if (itemId.equals(InvUtil.id(s.getItem()))) return s;
        return null;
    }

    static void click(Minecraft mc, AbstractContainerMenu menu, int slot, int button,
                      net.minecraft.world.inventory.ContainerInput input) {
        mc.gameMode.handleContainerInput(menu.containerId, slot, button, input, mc.player);
    }

    static void close(Minecraft mc) {
        if (mc.player == null) return;
        if (openMenu(mc) != null) mc.player.closeContainer();
        else if (mc.gui.screen() != null) mc.gui.setScreen(null);
    }
}
