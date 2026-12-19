package dev.buildingmod.macro.nav;

import baritone.api.BaritoneAPI;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.v4.BreakToolPicker;
import dev.buildingmod.macro.api.v4.V4Services;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Configures Baritone for macro playback. Only loaded when Baritone is present.
 * Visuals (path, goal, selection boxes, chat output) follow {@link Settings#showBaritoneVisuals}, off by default.
 */
final class BaritoneSetup {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/baritone");
    private static Boolean appliedVisuals;
    private static boolean behaviourApplied;

    private BaritoneSetup() {}

    /** Cheap to call every tick: only touches Baritone when the visuals setting changed. */
    static void sync() {
        if (!behaviourApplied) { applyBehaviour(); behaviourApplied = true; }
        boolean v = Settings.showBaritoneVisuals;
        if (appliedVisuals == null || appliedVisuals != v) { applyVisuals(v); appliedVisuals = v; }
        syncAreaTools();
    }

    private static int areaCheckTick;
    private static Boolean appliedAreaTool;

    /**
     * v4: Baritone must never dig with a server drill (it would break a 3x3x3/5x5x5 cube, maybe the build).
     * While one is in the inventory, Baritone's own tool switching and inventory moves are off and the
     * drill is kept out of the hand (another hotbar slot is selected).
     */
    private static void syncAreaTools() {
        BreakToolPicker picker = V4Services.breakTools;
        Minecraft mc = Minecraft.getInstance();
        if (picker == null || mc.player == null) return;
        try {
            if (areaCheckTick++ % 10 == 0) {
                Inventory inv = mc.player.getInventory();
                boolean has = false;
                for (int i = 0; i < 36 && !has; i++) has = picker.isAreaTool(inv.getItem(i));
                if (appliedAreaTool == null || appliedAreaTool != has) {
                    var s = BaritoneAPI.getSettings();
                    s.autoTool.value = !has;
                    s.allowInventory.value = !has;
                    appliedAreaTool = has;
                    if (has) LOG.info("A drill is in the inventory: Baritone tool switching is off while it is there");
                }
            }
            if (Boolean.TRUE.equals(appliedAreaTool)) {
                picker.putAwayAreaTool(mc);
                // Baritone's own tool switching is off, so it would dig with whatever is in the hand (often
                // the empty slot putAwayAreaTool picked). While it digs, hold the best normal tool (never a
                // drill) for the block it is breaking.
                if (mc.gameMode != null && mc.gameMode.isDestroying() && Services.inventory != null) {
                    Services.inventory.selectToolFor(mc, "*");
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.debug("Drill check failed", e);
        }
    }

    private static void applyVisuals(boolean show) {
        var s = BaritoneAPI.getSettings();
        s.renderPath.value = show;
        s.renderGoal.value = show;
        s.renderGoalXZBeacon.value = show && s.renderGoalXZBeacon.defaultValue;
        s.renderSelectionBoxes.value = show;
        s.renderSelection.value = show;
        s.renderCachedChunks.value = false;
        s.chatDebug.value = false;
        s.logAsToast.value = false;
        s.desktopNotifications.value = false;
        if (show) s.logger.reset();
        else s.logger.value = msg -> LOG.info(msg.getString());
    }

    /** Mine obstacles with the right tool, bridge and fill gaps/liquids, never break storage. */
    private static void applyBehaviour() {
        var s = BaritoneAPI.getSettings();
        s.allowBreak.value = true;
        s.autoTool.value = true;
        s.allowPlace.value = true;
        s.allowInventory.value = true;            // move throwaway blocks / tools into the hotbar
        s.allowPlaceInFluidsSource.value = true;  // fill lava/water sources to walk over them
        s.allowPlaceInFluidsFlow.value = true;
        s.assumeWalkOnWater.value = false;
        s.assumeWalkOnLava.value = false;
        s.allowParkour.value = false;             // predictable movement over speed
        s.enterPortal.value = false;
        s.avoidUpdatingFallingBlocks.value = true;
        s.itemSaver.value = Settings.minToolDurabilityPercent > 0;
        s.chatControl.value = false;              // "#" commands typed in chat are not hijacked

        List<Block> keep = new ArrayList<>(s.blocksToDisallowBreaking.value);
        for (Block b : new Block[]{Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL, Blocks.ENDER_CHEST,
                Blocks.HOPPER, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.CRAFTING_TABLE}) {
            if (!keep.contains(b)) keep.add(b);
        }
        s.blocksToDisallowBreaking.value = keep;
    }
}
