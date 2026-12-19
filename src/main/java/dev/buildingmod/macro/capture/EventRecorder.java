package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.extract.EventTypes;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Turns what happens in the world while recording into {@link CapturedEvent}s (absolute positions)
 * and adds them to the {@link EventLog}. Driven by {@link TickCapture} (begin / every tick / end) and
 * by Fabric API callbacks registered once in {@link #register()}.
 *
 * A right-click on a block with a block item is kept pending for a few ticks: if one of the two
 * candidate positions changes, it is a PLACE, otherwise a USE_BLOCK (chest, door, button...).
 */
public final class EventRecorder {
    /** Feet moved more than this in one tick (or the dimension changed) = teleport. */
    static final double TELEPORT_DISTANCE = 8.0;
    static final int POSITION_EVERY_TICKS = 10;
    static final int PLACE_WAIT_TICKS = 5;

    private static EventRecorder instance;

    private final EventLog log;
    private int tick;
    private Vec3 lastPos;
    private String lastDim;
    private final List<PendingUse> pending = new ArrayList<>();

    private record PendingUse(int tick, BlockPos clicked, Direction face, String itemId,
                              BlockPos[] candidates, BlockState[] before, int expiresAt) {}

    public EventRecorder(EventLog log) {
        this.log = log;
    }

    public static EventRecorder get() { return instance; }

    public EventLog log() { return log; }

    /** Registers the Fabric callbacks; call once from the module init. */
    public static void register(EventRecorder recorder) {
        instance = recorder;
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (recorder.active(player)) recorder.onUseBlock(level, player.getItemInHand(hand), hit);
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (recorder.active(player)) recorder.onUseItem(player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
            if (recorder.log.isOpen()) recorder.add(EventTypes.BREAK, pos.immutable(), null, blockId(state), "", -1, -1);
        });
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (!recorder.log.isOpen()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.level != null) { // exact feet position for the command marker
                recorder.add(EventTypes.POSITION, mc.player.blockPosition(), null, "", dimensionId(mc.level), -1, -1);
            }
            recorder.add(EventTypes.COMMAND, null, null, "", command, -1, -1);
        });
    }

    private boolean active(Player player) {
        return log.isOpen() && player instanceof LocalPlayer;
    }

    // ---- driven by TickCapture ----

    void begin(String name, long createdAtMillis) {
        log.begin(name, createdAtMillis);
        tick = 0;
        lastPos = null;
        lastDim = null;
        pending.clear();
    }

    /** After TickCapture added frame {@code frameIndex}. */
    void onTick(Minecraft mc, int frameIndex) {
        tick = frameIndex;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        Vec3 pos = p.position();
        String dim = dimensionId(mc.level);
        BlockPos feet = standingFeet(mc.level, p);
        if (lastPos != null && (pos.distanceTo(lastPos) > TELEPORT_DISTANCE || !dim.equals(lastDim))) {
            add(EventTypes.TELEPORT, feet, null, "", dim, -1, -1);
        } else if (lastPos == null || frameIndex % POSITION_EVERY_TICKS == 0) {
            add(EventTypes.POSITION, feet, null, "", dim, -1, -1);
        }
        lastPos = pos;
        lastDim = dim;
        resolvePending(mc.level, false);
    }

    void end(Minecraft mc) {
        if (mc != null && mc.level != null) resolvePending(mc.level, false);
        resolvePending(null, true);
        log.end();
    }

    void cancel() {
        pending.clear();
        log.discard();
    }

    // ---- callbacks ----

    private void onUseBlock(Level level, ItemStack stack, BlockHitResult hit) {
        BlockPos clicked = hit.getBlockPos().immutable();
        Direction face = hit.getDirection();
        String item = stack.isEmpty() ? "" : itemId(stack);
        for (PendingUse u : pending) {
            if (u.tick == tick && u.clicked.equals(clicked)) return; // second hand, same click
        }
        if (stack.getItem() instanceof BlockItem) {
            BlockPos[] cand = {clicked, clicked.relative(face)};
            BlockState[] before = {level.getBlockState(cand[0]), level.getBlockState(cand[1])};
            pending.add(new PendingUse(tick, clicked, face, item, cand, before, tick + PLACE_WAIT_TICKS));
        } else {
            add(EventTypes.USE_BLOCK, clicked, face, item, "", -1, -1);
        }
    }

    private void onUseItem(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof BlockItem) return;
        add(EventTypes.USE_ITEM, null, null, itemId(stack), "", -1, -1);
    }

    /** Called from the GUI click mixin. */
    public void onGuiClick(int slot, int button, String clickType, String title, String itemInSlot) {
        if (!log.isOpen()) return;
        add(EventTypes.GUI_CLICK, null, null, itemInSlot, EventTypes.guiText(clickType, title), slot, button);
    }

    private void resolvePending(Level level, boolean flushAll) {
        Iterator<PendingUse> it = pending.iterator();
        while (it.hasNext()) {
            PendingUse u = it.next();
            int placedAt = -1;
            if (level != null) {
                for (int i = 0; i < u.candidates.length; i++) {
                    BlockState now = level.getBlockState(u.candidates[i]);
                    if (now != u.before[i] && !now.isAir()) { placedAt = i; break; }
                }
            }
            if (placedAt >= 0) {
                BlockState now = level.getBlockState(u.candidates[placedAt]);
                addAt(u.tick, EventTypes.PLACE, u.candidates[placedAt], u.face, blockId(now), placeProps(String.valueOf(now)), -1, -1);
                it.remove();
            } else if (flushAll || tick >= u.expiresAt) {
                addAt(u.tick, EventTypes.USE_BLOCK, u.clicked, u.face, u.itemId, "", -1, -1);
                it.remove();
            }
        }
    }

    private void add(String type, BlockPos pos, Direction face, String id, String text, int slot, int button) {
        addAt(tick, type, pos, face, id, text, slot, button);
    }

    private void addAt(int t, String type, BlockPos pos, Direction face, String id, String text, int slot, int button) {
        log.add(new CapturedEvent(t, type, pos, face, id == null ? "" : id, text == null ? "" : text, slot, button));
    }

    // ---- helpers ----

    /**
     * Feet block for POSITION events. Sneaking over an edge, the player's centre hangs above air while
     * the block next to it holds them up; recording that air block made playback walk into the hole.
     * Then the block above the supporting one is used (see SneakRules.standingFeet).
     */
    public static BlockPos standingFeet(Level level, Player p) {
        BlockPos feet = p.blockPosition();
        if (!p.onGround()) return feet;
        return dev.buildingmod.macro.sneak.SneakRules.standingFeet(feet, p.getX(), p.getZ(),
                p.getBbWidth() / 2.0, b -> !level.getBlockState(b).getCollisionShape(level, b).isEmpty());
    }

    static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Block-state properties that say how a placed block is turned (PlaceAim follows them). */
    static final java.util.Set<String> PLACE_PROPS = java.util.Set.of("facing", "axis", "half", "type");

    /**
     * The turn of a placed block as "[facing=south,half=bottom]" (empty if it has none), from the state's
     * text "Block{minecraft:oak_stairs}[facing=south,half=bottom,shape=straight,waterlogged=false]".
     * Stored in the PLACE event's text so a moved or turned build places stairs, logs and slabs the same way.
     */
    static String placeProps(String state) {
        if (state == null) return "";
        int open = state.indexOf('[');
        if (open < 0 || !state.endsWith("]")) return "";
        StringBuilder sb = new StringBuilder();
        for (String kv : state.substring(open + 1, state.length() - 1).split(",")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            String k = kv.substring(0, e).trim();
            if (!PLACE_PROPS.contains(k)) continue;
            sb.append(sb.isEmpty() ? "[" : ",").append(k).append('=').append(kv.substring(e + 1).trim());
        }
        return sb.isEmpty() ? "" : sb.append(']').toString();
    }

    static String blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    /** "minecraft:overworld" from the level's ResourceKey (parsed from toString to stay version-proof). */
    static String dimensionId(Level level) {
        return parseResourceKey(String.valueOf(level.dimension()));
    }

    /** "ResourceKey[minecraft:dimension / minecraft:the_nether]" -> "minecraft:the_nether". */
    static String parseResourceKey(String s) {
        int slash = s.lastIndexOf(" / ");
        int end = s.lastIndexOf(']');
        if (slash >= 0 && end > slash) return s.substring(slash + 3, end).strip();
        return s;
    }
}
